package com.northstar.zerog.client;

import com.northstar.zerog.block.HandleBlock;
import com.northstar.zerog.client.handle.ClientHandleHandler;
import com.northstar.zerog.client.handle.PlayerHoldingHandleRenderer;
import com.northstar.zerog.handle.HoldingHandlePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public class NorthstarClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        HandleBlock.clientGrab = ClientHandleHandler::startHold;
        ClientTickEvents.END_CLIENT_TICK.register(ClientHandleHandler::tick);
        ClientPlayNetworking.registerGlobalReceiver(HoldingHandlePayload.ID, (payload, context) -> PlayerHoldingHandleRenderer.updatePlayerList(payload.uuids()));
    }
}
