package com.example.zombieai.client;

import com.example.zombieai.ZombieAIMod;
import com.example.zombieai.ai.ZombieScale;
import com.example.zombieai.net.ParkourPacket;
import com.example.zombieai.parkour.Anim;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

public final class ParkourClient {
    private ParkourClient() {}

    public static void receive(ParkourPacket msg) {
        if (Minecraft.getInstance().level == null) return;
        Entity e = Minecraft.getInstance().level.getEntity(msg.id());
        if (e != null) Anim.set(e, msg.action(), msg.yaw(), msg.duration(), msg.right());
    }

    @Mod.EventBusSubscriber(modid = ZombieAIMod.MODID, value = Dist.CLIENT)
    public static final class Ticks {
        @SubscribeEvent
        public static void tick(LivingEvent.LivingTickEvent event) {
            LivingEntity e = event.getEntity();
            if (!e.level().isClientSide || !ZombieScale.applies(e)) return;
            Anim a = Anim.get(e);
            if (a == null || a.action().reaction()) return;   // hit reactions turn freely (their yaw means something else)
            e.yBodyRot = e.yHeadRot = a.yaw();
            e.setYRot(a.yaw());
        }
    }

    @Mod.EventBusSubscriber(modid = ZombieAIMod.MODID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        /** Fresh Animations and other packs would overwrite the parkour pose: ask EMF to pause them meanwhile. */
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            try {
                Function<Object, Boolean> busy = o -> o instanceof Entity e && Anim.get(e) != null;
                Class.forName("traben.entity_model_features.EMFAnimationApi")
                        .getMethod("registerPauseCondition", Function.class)
                        .invoke(null, busy);
            } catch (ClassNotFoundException ignored) {
                // EMF not installed
            } catch (ReflectiveOperationException ex) {
                System.out.println("[zombieai] This EMF version cannot pause pack animations: " + ex);
            }
        }
    }
}
