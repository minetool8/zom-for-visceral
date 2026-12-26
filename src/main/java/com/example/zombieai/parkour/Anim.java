package com.example.zombieai.parkour;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;

/** What a zombie is doing right now. Client and server keep separate maps: entities compare by id. */
public record Anim(Action action, int startTick, float yaw, int duration, boolean right) {
    private static final Map<Entity, Anim> SERVER = new WeakHashMap<>();
    private static final Map<Entity, Anim> CLIENT = new WeakHashMap<>();

    private static Map<Entity, Anim> map(Entity e) { return e.level().isClientSide ? CLIENT : SERVER; }

    public static Anim get(Entity e) { return map(e).get(e); }

    public static void set(Entity e, Action a, float yaw, int duration, boolean right) {
        if (a == Action.NONE) map(e).remove(e);
        else map(e).put(e, new Anim(a, e.tickCount, yaw, duration, right));
        e.refreshDimensions();
    }

    public float ticks(Entity e, float partial) { return Math.max(0, e.tickCount - startTick + partial); }
}
