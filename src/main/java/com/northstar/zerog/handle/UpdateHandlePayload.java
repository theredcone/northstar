package com.northstar.zerog.handle;

import com.northstar.zerog.Northstar;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

public record UpdateHandlePayload(float desiredRange, boolean remove, BlockPos pos) implements CustomPayload {
    public static final Id<UpdateHandlePayload> ID = new Id<>(Northstar.id("update_player_handle"));

    public static final PacketCodec<RegistryByteBuf, UpdateHandlePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.FLOAT, UpdateHandlePayload::desiredRange,
            PacketCodecs.BOOL, UpdateHandlePayload::remove,
            BlockPos.PACKET_CODEC, UpdateHandlePayload::pos,
            UpdateHandlePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
