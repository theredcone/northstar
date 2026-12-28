package com.northstar.zerog.handle;

import com.northstar.zerog.Northstar;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Uuids;

import java.util.HashSet;
import java.util.UUID;

public record HoldingHandlePayload(HashSet<UUID> uuids) implements CustomPayload {
    public static final Id<HoldingHandlePayload> ID = new Id<>(Northstar.id("players_holding_handles"));

    public static final PacketCodec<RegistryByteBuf, HoldingHandlePayload> CODEC = PacketCodec.tuple(
            PacketCodecs.collection(HashSet::new, Uuids.PACKET_CODEC), HoldingHandlePayload::uuids,
            HoldingHandlePayload::new
    );

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
