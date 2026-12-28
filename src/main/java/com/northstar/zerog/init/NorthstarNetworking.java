package com.northstar.zerog.init;

import com.northstar.zerog.block.HandleBlockEntity;
import com.northstar.zerog.handle.HoldingHandlePayload;
import com.northstar.zerog.handle.ServerHandleHoldingHandler;
import com.northstar.zerog.handle.UpdateHandlePayload;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.World;

public final class NorthstarNetworking {
    public static void init() {
        PayloadTypeRegistry.playC2S().register(UpdateHandlePayload.ID, UpdateHandlePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(HoldingHandlePayload.ID, HoldingHandlePayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(UpdateHandlePayload.ID, (payload, context) -> handle(payload, context.player()));
        ServerTickEvents.END_SERVER_TICK.register(ServerHandleHoldingHandler::tick);
    }

    private static void handle(UpdateHandlePayload payload, ServerPlayerEntity player) {
        World world = player.getWorld();

        if (!world.isChunkLoaded(payload.pos())) return;

        if (payload.remove()) {
            ServerHandleHoldingHandler.stopHolding(player);
        }

        if (world.getBlockEntity(payload.pos()) instanceof HandleBlockEntity handle) {
            if (payload.remove()) {
                handle.stopGrabbingServer(player.getUuid());
            } else {
                ServerHandleHoldingHandler.startHolding(player);
                handle.startGrabbingServer(player.getUuid(), payload.desiredRange());
            }
        }
    }
}
