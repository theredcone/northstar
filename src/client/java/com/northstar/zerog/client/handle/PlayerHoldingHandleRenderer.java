package com.northstar.zerog.client.handle;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.player.PlayerEntity;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class PlayerHoldingHandleRenderer {
    private static final Set<UUID> HOLDING = new HashSet<>();

    public static void updatePlayerList(Collection<UUID> uuids) {
        HOLDING.clear();
        HOLDING.addAll(uuids);
    }

    public static void afterSetAngles(PlayerEntity player, BipedEntityModel<?> model) {
        if (!HOLDING.contains(player.getUuid()) || MinecraftClient.getInstance().isPaused()) return;

        model.leftArm.roll = 0.0F;
        model.rightArm.roll = 0.0F;

        model.leftArm.pitch = (float) Math.toRadians(-80.0) + model.head.pitch;
        model.rightArm.pitch = (float) Math.toRadians(-80.0) + model.head.pitch;

        model.rightArm.yaw = (float) Math.toRadians(-15.0);
        model.leftArm.yaw = (float) Math.toRadians(15.0);
    }
}
