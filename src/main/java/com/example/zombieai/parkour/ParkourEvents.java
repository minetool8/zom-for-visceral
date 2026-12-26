package com.example.zombieai.parkour;

import com.example.zombieai.ZombieAIMod;
import com.example.zombieai.ai.ZombieScale;
import com.example.zombieai.net.ParkourPacket;
import com.example.zombieai.net.ZombieNet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.EntityEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = ZombieAIMod.MODID)
public final class ParkourEvents {
    private ParkourEvents() {}

    /** Saved in the middle of a climb: give gravity back. */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob)) return;
        if (mob.getPersistentData().getBoolean(ParkourGoal.NO_GRAVITY)) {
            mob.setNoGravity(false);
            mob.getPersistentData().remove(ParkourGoal.NO_GRAVITY);
        }
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof Mob mob && ZombieScale.applies(mob) && ParkourGoal.busy(mob)
                && event.getEntity() instanceof ServerPlayer player) {
            ZombieNet.sendTo(player, ParkourPacket.of(mob));
        }
    }

    /** Low hitbox while prone / sliding. Runs before the per-zombie size scaling (priority LOWEST). */
    @SubscribeEvent
    public static void onSize(EntityEvent.Size event) {
        if (!ZombieScale.applies(event.getEntity())) return;
        Anim a = Anim.get(event.getEntity());
        if (a != null && a.action().low()) {
            event.setNewSize(EntityDimensions.scalable(0.6F, 0.6F));
            event.setNewEyeHeight(0.4F);
        }
    }
}
