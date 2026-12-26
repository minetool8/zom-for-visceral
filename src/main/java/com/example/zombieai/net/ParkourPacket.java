package com.example.zombieai.net;

import com.example.zombieai.parkour.Action;
import com.example.zombieai.parkour.Anim;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

public record ParkourPacket(int id, Action action, float yaw, int duration, boolean right) {
    public static ParkourPacket of(Entity e) {
        Anim a = Anim.get(e);
        if (a == null) return new ParkourPacket(e.getId(), Action.NONE, 0, 0, false);
        return new ParkourPacket(e.getId(), a.action(), a.yaw(), a.duration(), a.right());
    }

    public void encode(FriendlyByteBuf b) {
        b.writeVarInt(id);
        b.writeEnum(action);
        b.writeFloat(yaw);
        b.writeVarInt(duration);
        b.writeBoolean(right);
    }

    public static ParkourPacket decode(FriendlyByteBuf b) {
        return new ParkourPacket(b.readVarInt(), b.readEnum(Action.class), b.readFloat(), b.readVarInt(), b.readBoolean());
    }

    public void handle(Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> com.example.zombieai.client.ParkourClient.receive(this)));
        ctx.get().setPacketHandled(true);
    }
}
