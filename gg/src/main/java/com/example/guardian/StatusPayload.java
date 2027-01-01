package com.example.guardian;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

// cooldowns are indexed by power number
public record StatusPayload(boolean active, boolean holding, int[] cooldowns) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StatusPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("golden-guardian", "status"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StatusPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.active);
                buf.writeBoolean(p.holding);
                for (int i = 0; i < 7; i++) buf.writeVarInt(p.cooldowns[i]);
            },
            buf -> {
                boolean active = buf.readBoolean();
                boolean holding = buf.readBoolean();
                int[] cooldowns = new int[7];
                for (int i = 0; i < 7; i++) cooldowns[i] = buf.readVarInt();
                return new StatusPayload(active, holding, cooldowns);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
