package com.example.guardian;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

// Tells clients to draw a shape
public record FxPayload(int kind, int entity, Vec3 from, Vec3 to) implements CustomPacketPayload {
    public static final int AURA = 0, BEAM = 1, NOVA = 2, HOLD = 3, STAR = 4, SLAM = 5, SHIELD = 6, BOOM = 7;

    public static final CustomPacketPayload.Type<FxPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("golden-guardian", "fx"));

    public static final StreamCodec<RegistryFriendlyByteBuf, FxPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.kind);
                buf.writeVarInt(p.entity);
                for (Vec3 v : new Vec3[] {p.from, p.to}) {
                    buf.writeDouble(v.x);
                    buf.writeDouble(v.y);
                    buf.writeDouble(v.z);
                }
            },
            buf -> new FxPayload(buf.readVarInt(), buf.readVarInt(),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
