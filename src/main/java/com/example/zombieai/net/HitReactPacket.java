package com.example.zombieai.net;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/** Server -> client: a zombie screams; the client plays the scream animation (arms up and down, head up). */
public class HitReactPacket {
    public static final int KIND_SCREAM = 1;     // pitchBack = ticks before the scream, rollRight = total ticks, twistBack = ticks after it

    public final int entityId;
    public final int kind;
    public final float pitchBack;   // ticks before the scream
    public final float rollRight;   // ticks in all
    public final float twistBack;   // ticks after it

    public HitReactPacket(int entityId, int kind, float pitchBack, float rollRight, float twistBack) {
        this.entityId = entityId;
        this.kind = kind;
        this.pitchBack = pitchBack;
        this.rollRight = rollRight;
        this.twistBack = twistBack;
    }

    public static void encode(HitReactPacket p, FriendlyByteBuf buf) {
        buf.writeVarInt(p.entityId);
        buf.writeByte(p.kind);
        buf.writeFloat(p.pitchBack);
        buf.writeFloat(p.rollRight);
        buf.writeFloat(p.twistBack);
    }

    public static HitReactPacket decode(FriendlyByteBuf buf) {
        return new HitReactPacket(buf.readVarInt(), buf.readByte(), buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    public static void handle(HitReactPacket p, Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.example.zombieai.client.ReactClient.accept(p)));
        ctx.get().setPacketHandled(true);
    }
}
