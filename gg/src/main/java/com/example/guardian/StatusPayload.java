package com.example.guardian;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public record StatusPayload(boolean active, int beam, int nova, int lift, int dark, boolean holding)
        implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StatusPayload> TYPE =
            new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath("golden-guardian", "status"));

    public static final StreamCodec<RegistryFriendlyByteBuf, StatusPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, StatusPayload::active,
            ByteBufCodecs.VAR_INT, StatusPayload::beam,
            ByteBufCodecs.VAR_INT, StatusPayload::nova,
            ByteBufCodecs.VAR_INT, StatusPayload::lift,
            ByteBufCodecs.VAR_INT, StatusPayload::dark,
            ByteBufCodecs.BOOL, StatusPayload::holding,
            StatusPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
