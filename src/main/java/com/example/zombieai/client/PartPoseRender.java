package com.example.zombieai.client;

import com.example.zombieai.ZombieAIMod;
import com.example.zombieai.ai.ZombieScale;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

/**
 * Draws the scream pose part by part through the zombie's OWN model: the renderer keeps drawing (so the model, textures and
 * variations of resource packs / Entity Model Features / Entity Texture Features stay), only the pose of each body part is
 * replaced for the moment it is drawn, blended with the model's live pose at the start and the end of the scream.
 */
@Mod.EventBusSubscriber(modid = ZombieAIMod.MODID, value = Dist.CLIENT)
public final class PartPoseRender {
    private PartPoseRender() {}

    private static boolean partMode = true;      // false after the model turned out not to draw through its part fields
    private static int partFails;
    private static boolean active, called;
    private static com.example.zombieai.parkour.Anim parkour;   // set while drawing a parkour move
    private static LivingEntity parkourEntity;
    private static float parkourPartial;
    private static boolean pushed;      // body transform pushed onto the pose stack
    private static float curW = 1.0F;   // 1 = the pose replaces the live one, less = blended with it
    private static final float[][] TARGET = new float[7][7];   // joint x, y, z, angle, splay, roll, own yaw (L frame)
    private static java.lang.reflect.Field[] partFields;
    private static final ModelPart[] ORIG = new ModelPart[7];

    /**
     * Stands in for one part of the model while a pose plays. The pose (position + angles) is written straight into the
     * real part for the moment it is drawn, so whatever the pack animated (Fresh Animations offsets, idle angles) cannot
     * leave the part detached from the body. The real part still draws itself (model, children, textures).
     */
    private static final class PartProxy extends ModelPart {
        private final ModelPart orig;
        private final int idx;
        private final float[] saved = new float[6];
        private final float[] base = new float[6];     // vanilla pose of this frame
        private final float[] posed = new float[6];    // what we last wrote into this proxy
        private boolean hasPosed;

        PartProxy(ModelPart orig, int idx) {
            super(java.util.List.of(), java.util.Map.of());
            this.orig = orig;
            this.idx = idx;
            this.skipDraw = orig.skipDraw;
            this.visible = orig.visible;
            this.copyFrom(orig);   // setupAnim does not write every field (leg x for one)
        }

        /** Other mods switch flags on the model's parts through getAllParts(): the stand-in passes the real subtree on. */
        @Override
        public java.util.stream.Stream<ModelPart> getAllParts() {
            return java.util.stream.Stream.concat(java.util.stream.Stream.of(this), orig.getAllParts());
        }

        private void pose() {
            ModelPart o = orig;
            saved[0] = o.x; saved[1] = o.y; saved[2] = o.z; saved[3] = o.xRot; saved[4] = o.yRot; saved[5] = o.zRot;
            if (parkour != null) {
                poseParkour();
                return;
            }
            float[] q = TARGET[idx];
            // rotation in the entity frame -> the model frame (x and y flipped), then to the part's z-y-x angles
            Matrix4f r = new Matrix4f().rotateY(rad(q[4])).rotateZ(rad(q[5])).rotateX(rad(q[3])).rotateY(rad(q[6]));
            Matrix4f f = new Matrix4f().scale(-1.0F, -1.0F, 1.0F);
            Matrix4f m = f.mul(r, new Matrix4f()).mul(f);
            float sb = Mth.clamp(-m.m02(), -1.0F, 1.0F);
            float b = (float) Math.asin(sb), a, c;
            if (Math.abs(sb) < 0.9999F) { a = (float) Math.atan2(m.m12(), m.m22()); c = (float) Math.atan2(m.m01(), m.m00()); }
            else { a = (float) Math.atan2(-m.m21(), m.m11()); c = 0.0F; }
            float w = curW;
            o.x = saved[0] + (-16.0F * q[0] - saved[0]) * w;
            o.y = saved[1] + (24.016F - 16.0F * q[1] - saved[1]) * w;
            o.z = saved[2] + (16.0F * q[2] - saved[2]) * w;
            o.xRot = saved[3] + (a - saved[3]) * w;
            o.yRot = saved[4] + (b - saved[4]) * w;
            o.zRot = saved[5] + (c - saved[5]) * w;
            // the stand-in's own fields carry the pose too: layers that copy the parent's part poses (armor) stay attached
            this.x = o.x; this.y = o.y; this.z = o.z; this.xRot = o.xRot; this.yRot = o.yRot; this.zRot = o.zRot;
        }

        /** setupAnim has written the vanilla pose into this proxy; build the parkour pose on top of it. */
        private void poseParkour() {
            float[] now = { x, y, z, xRot, yRot, zRot };
            // drawn twice in one frame (armour, held item): do not stack the pose on itself
            if (!hasPosed || !java.util.Arrays.equals(now, posed)) System.arraycopy(now, 0, base, 0, 6);
            ParkourPoses.apply(parkourEntity, parkour, parkourPartial, idx, base, orig);
            this.x = orig.x; this.y = orig.y; this.z = orig.z;
            this.xRot = orig.xRot; this.yRot = orig.yRot; this.zRot = orig.zRot;
            posed[0] = x; posed[1] = y; posed[2] = z; posed[3] = xRot; posed[4] = yRot; posed[5] = zRot;
            hasPosed = true;
        }

        private void unpose() {
            orig.x = saved[0]; orig.y = saved[1]; orig.z = saved[2];
            orig.xRot = saved[3]; orig.yRot = saved[4]; orig.zRot = saved[5];
        }

        @Override
        public void translateAndRotate(PoseStack ps) {
            if (!active) { orig.translateAndRotate(ps); return; }
            pose();
            try { orig.translateAndRotate(ps); } finally { unpose(); }
        }

        @Override
        public void render(PoseStack ps, VertexConsumer vc, int light, int overlay, float r, float g, float b, float a) {
            if (!active) { orig.render(ps, vc, light, overlay, r, g, b, a); return; }
            called = true;
            pose();
            try { orig.render(ps, vc, light, overlay, r, g, b, a); } finally { unpose(); }
        }
    }

    private static boolean swapParts(HumanoidModel<?> m, boolean install) {
        try {
            if (partFields == null) {
                ModelPart[] mp = {m.rightLeg, m.leftLeg, m.body, m.rightArm, m.leftArm, m.head, m.hat};
                java.lang.reflect.Field[] fs = new java.lang.reflect.Field[7];
                for (java.lang.reflect.Field f : HumanoidModel.class.getDeclaredFields()) {
                    if (f.getType() != ModelPart.class || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    Object v = f.get(m);
                    for (int i = 0; i < 7; i++) if (v == mp[i]) fs[i] = f;
                }
                for (java.lang.reflect.Field f : fs) if (f == null) return false;
                partFields = fs;
            }
            if (install) {
                ORIG[0] = m.rightLeg; ORIG[1] = m.leftLeg; ORIG[2] = m.body; ORIG[3] = m.rightArm;
                ORIG[4] = m.leftArm; ORIG[5] = m.head; ORIG[6] = m.hat;
                for (int i = 0; i < 7; i++) partFields[i].set(m, new PartProxy(ORIG[i], i));
            } else {
                for (int i = 0; i < 7; i++) if (ORIG[i] != null) partFields[i].set(m, ORIG[i]);
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            ZombieAIMod.LOGGER.warn("Could not swap the model parts for the scream pose: {}", ex.toString());
            return false;
        }
    }

    private static void joint(int i, float x, float y, float z, float a, float splay, float roll, float yaw) {
        float[] t = TARGET[i];
        t[0] = x; t[1] = y; t[2] = z; t[3] = a; t[4] = splay; t[5] = roll; t[6] = yaw;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void pre(RenderLivingEvent.Pre<?, ?> ev) {
        active = false;
        LivingEntity e = ev.getEntity();
        if (!ZombieScale.applies(e)) return;
        parkour = null;
        com.example.zombieai.parkour.Anim hurt = com.example.zombieai.parkour.Anim.get(e);
        // a crawler cannot stand up to scream
        ReactClient.Result rr = hurt != null && hurt.action() == com.example.zombieai.parkour.Action.CRAWL
                ? null : ReactClient.pose(e, ev.getPartialTick());   // the scream: a standing pose, blended with the live pose
        if (rr == null) {
            startParkour(ev, e);
            return;
        }
        com.example.zombieai.ai.PoseRig.Out o = rr.out;
        curW = rr.weight;
        if (partMode && ev.getRenderer().getModel() instanceof HumanoidModel<?> hm) {
            joint(0, 0.119F, o.hipY, o.hipZ, o.leg[0], o.legSplay[0], 0, 0);
            joint(1, -0.119F, o.hipY, o.hipZ, o.leg[1], o.legSplay[1], 0, 0);
            joint(2, 0.0F, o.neckY, o.neckZ, o.torso, 0, 0, 0);
            joint(3, 0.3125F, o.shoulderY[0], o.shoulderZ[0], o.arm[0], o.armSplay[0], o.armRoll[0], 0);
            joint(4, -0.3125F, o.shoulderY[1], o.shoulderZ[1], o.arm[1], o.armSplay[1], o.armRoll[1], 0);
            joint(5, 0.0F, o.neckY, o.neckZ, o.head, 0, o.headRoll, o.headYaw);
            joint(6, 0.0F, o.neckY, o.neckZ, o.head, 0, o.headRoll, o.headYaw);
            if (swapParts(hm, true)) {
                active = true;
                called = false;
            } else {
                partMode = false;
            }
        }
    }

    private static void startParkour(RenderLivingEvent.Pre<?, ?> ev, LivingEntity e) {
        com.example.zombieai.parkour.Anim a = com.example.zombieai.parkour.Anim.get(e);
        if (a == null || e.isDeadOrDying() && a.action() != com.example.zombieai.parkour.Action.CRAWL) return;
        float pt = ev.getPartialTick();

        // whole-body turn: the renderer applies the body yaw after this event, so wrap our turn in that yaw
        float yaw = 180.0F - Mth.rotLerp(pt, e.yBodyRotO, e.yBodyRot);
        PoseStack ps = ev.getPoseStack();
        ps.pushPose();
        pushed = true;
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(yaw));
        ParkourPoses.body(e, ps, pt);
        ps.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-yaw));

        if (partMode && ev.getRenderer().getModel() instanceof HumanoidModel<?> hm) {
            parkour = a;
            parkourEntity = e;
            parkourPartial = pt;
            if (swapParts(hm, true)) {
                active = true;
                called = false;
            } else {
                partMode = false;
                parkour = null;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void post(RenderLivingEvent.Post<?, ?> ev) {
        if (pushed) {
            ev.getPoseStack().popPose();
            pushed = false;
        }
        if (!active) return;
        active = false;
        if (ev.getRenderer().getModel() instanceof HumanoidModel<?> hm) swapParts(hm, false);
        if (!called && partMode && ++partFails >= 3) {
            partMode = false;
            ZombieAIMod.LOGGER.warn("This zombie model does not draw through its part fields: scream and parkour limb poses are skipped");
        } else if (called && partFails > 0) {
            partFails = 0;
        }
    }

    private static float rad(float d) { return d * Mth.DEG_TO_RAD; }
}
