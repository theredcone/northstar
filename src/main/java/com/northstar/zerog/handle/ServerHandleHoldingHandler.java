package com.northstar.zerog.handle;

import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

public final class ServerHandleHoldingHandler {
    private static final Map<UUID, Integer> HOLDING = new HashMap<>();
    private static int ticks;

    public static void startHolding(ServerPlayerEntity player) {
        if (HOLDING.put(player.getUuid(), 20) == null) sync(player.server);
    }

    public static void stopHolding(ServerPlayerEntity player) {
        if (HOLDING.remove(player.getUuid()) != null) sync(player.server);
    }

    public static boolean isHolding(ServerPlayerEntity player) {
        return HOLDING.containsKey(player.getUuid());
    }

    public static void tick(MinecraftServer server) {
        ticks++;

        int before = HOLDING.size();

        HOLDING.entrySet().removeIf(entry -> {
            entry.setValue(entry.getValue() - 1);
            return entry.getValue() <= 0;
        });

        if (ticks % 10 == 0 || before != HOLDING.size()) sync(server);
    }

    private static void sync(MinecraftServer server) {
        HoldingHandlePayload payload = new HoldingHandlePayload(new HashSet<>(HOLDING.keySet()));
        for (ServerPlayerEntity player : PlayerLookup.all(server)) {
            ServerPlayNetworking.send(player, payload);
        }
    }
}
