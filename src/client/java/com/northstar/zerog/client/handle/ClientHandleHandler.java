package com.northstar.zerog.client.handle;

import com.northstar.zerog.block.HandleBlock;
import com.northstar.zerog.block.HandleBlockEntity;
import com.northstar.zerog.handle.UpdateHandlePayload;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import doctor4t.rfts.cca.RFTSComponents;
import doctor4t.rfts.cca.entity.ZeroGPlayerComponent;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

public final class ClientHandleHandler {
    @Nullable
    private static BlockPos grabbedPos;
    private static float desiredRange = -1;
    private static boolean movingSubLevel;
    private static int usedBlockCountdown;
    @Nullable
    private static Vector3d lastTarget;
    private static final Vector3d lastTargetVelocity = new Vector3d();

    public static boolean isActive() {
        return grabbedPos != null;
    }

    public static boolean isMovingSubLevel() {
        return isActive() && movingSubLevel;
    }

    public static void markBlockUsed() {
        usedBlockCountdown = 4;
    }

    public static void startHold(BlockPos pos) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;

        if (player == null || !HandleBlock.canInteractWithHandle(player)) return;
        if (!(player.getWorld().getBlockEntity(pos) instanceof HandleBlockEntity handle)) return;

        if (isActive()) stop();

        Vector3d grab = Sable.HELPER.projectOutOfSubLevel(player.getWorld(), handle.getGrabCenter());
        Vec3d eye = player.getEyePos();

        desiredRange = (float) Math.min(grab.distance(eye.x, eye.y, eye.z), maxRange(player));
        movingSubLevel = player.isSneaking();
        grabbedPos = pos.toImmutable();
        lastTarget = null;
        lastTargetVelocity.zero();

        player.swingHand(Hand.MAIN_HAND);
        client.options.attackKey.setPressed(false);

        send(desiredRange, false);
    }

    public static void tick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;

        if (player == null || world == null) {
            grabbedPos = null;
            desiredRange = -1;

            return;
        }

        if (usedBlockCountdown > 0) usedBlockCountdown--;

        if (isActive()) {
            if (client.currentScreen != null || !client.options.useKey.isPressed() || activeTick(client, world, player)) {
                stop();
            }
        } else {
            tryCatch(client, world, player);
        }
    }

    private static boolean activeTick(MinecraftClient client, ClientWorld world, ClientPlayerEntity player) {
        ChunkPos chunk = new ChunkPos(grabbedPos);
        SubLevelContainer container = SubLevelContainer.getContainer(world);

        if (container != null && container.inBounds(chunk) && Sable.HELPER.getContaining(world, chunk) == null) return true;
        if (player.isDead() || player.isSpectator() || !HandleBlock.canInteractWithHandle(player)) return true;
        if (!(world.getBlockEntity(grabbedPos) instanceof HandleBlockEntity handle)) return true;

        Vector3d target = Sable.HELPER.projectOutOfSubLevel(world, handle.getGrabCenter());
        Vec3d eye = player.getEyePos();

        double reach = player.getBlockInteractionRange() + 4.0;

        if (target.distanceSquared(eye.x, eye.y, eye.z) >= reach * reach) return true;

        if (!client.gameRenderer.getCamera().isThirdPerson()) {
            player.handSwingTicks = 0;
            player.handSwinging = true;
            player.preferredHand = Hand.MAIN_HAND;
        }

        if (player.isFallFlying()) player.stopFallFlying();

        ZeroGPlayerComponent zeroG = RFTSComponents.ZERO_G.getNullable(player);

        if (zeroG != null && zeroG.isInZeroG()) {
            if (player.input.pressingForward) deltaRange(player, -0.5F);
            if (player.input.pressingBack) deltaRange(player, 0.5F);

            send(desiredRange, false);
            pullZeroG(player, zeroG, target);

            return false;
        }

        if (movingSubLevel || player.getAbilities().flying) {
            send(desiredRange, false);
            return false;
        }

        if (player.input.pressingForward) deltaRange(player, -0.5F);
        if (player.input.pressingBack) deltaRange(player, 0.5F);

        send(-1, false);

        Vec3d look = player.getRotationVector();
        Vec3d goalEye = JOMLConversion.toMojang(target).add(look.multiply(-(desiredRange * 0.4F) - Math.max(-look.y, 0)));
        Vec3d difference = goalEye.subtract(eye);

        double length = difference.length();

        if (length > 2.0) difference = difference.multiply(2.0 / length);

        player.setVelocity(player.getVelocity().multiply(0.25).add(difference.multiply(0.3)));
        player.onLanding();

        return false;
    }

    private static void tryCatch(MinecraftClient client, ClientWorld world, ClientPlayerEntity player) {
        if (client.currentScreen != null) return;
        if (!client.options.useKey.isPressed() || client.options.sneakKey.isPressed()) return;
        if (player.isUsingItem() || player.isSpectator() || usedBlockCountdown > 0) return;
        if (!HandleBlock.canInteractWithHandle(player)) return;

        double length = player.getVelocity().length();

        Vec3d moveDir = player.getVelocity().normalize();
        Vec3d reach = player.getRotationVector().multiply(player.getBlockInteractionRange());

        for (double i = -0.2; i < length; i += 0.2) {
            Vec3d origin = player.getEyePos().add(moveDir.multiply(i));
            BlockHitResult hit = world.raycast(new RaycastContext(origin, origin.add(reach), RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));

            if (hit.getType() == HitResult.Type.BLOCK && world.getBlockState(hit.getBlockPos()).getBlock() instanceof HandleBlock) {
                startHold(hit.getBlockPos());
                return;
            }
        }
    }

    private static void pullZeroG(ClientPlayerEntity player, ZeroGPlayerComponent zeroG, Vector3d target) {
        Vector3d targetVelocity = lastTarget == null ? new Vector3d() : target.sub(lastTarget, new Vector3d());

        if (targetVelocity.lengthSquared() > 16.0) targetVelocity.zero();

        Vector3d look = zeroG.getOrientation().transform(new Vector3d(0, 0, -1));
        Vector3d difference = look.mul(-desiredRange * 0.4)
                .add(target)
                .sub(player.getX(), player.getEyeY(), player.getZ());

        if (difference.length() > 2.0) difference.normalize(2.0);
        if (difference.length() > 2.0) difference.normalize(2.0);

        Vec3d current = player.getVelocity();

        Vector3d velocity = new Vector3d(current.x, current.y, current.z)
                .sub(lastTargetVelocity)
                .mul(0.25)
                .add(difference.mul(0.3))
                .add(targetVelocity);

        player.setVelocity(velocity.x, velocity.y, velocity.z);
        zeroG.getVelocity().set(velocity);
        player.onLanding();

        lastTarget = new Vector3d(target);
        lastTargetVelocity.set(targetVelocity);
    }

    public static void onScroll(double delta) {
        ClientPlayerEntity player = MinecraftClient.getInstance().player;

        if (isActive() && player != null) {
            deltaRange(player, (float) delta);
        }
    }

    private static double maxRange(ClientPlayerEntity player) {
        return Math.min(player.getBlockInteractionRange(), HandleBlockEntity.MAX_HANDLE_RANGE);
    }

    private static void deltaRange(ClientPlayerEntity player, float delta) {
        desiredRange = (float) MathHelper.clamp(desiredRange + delta, 1.0, maxRange(player));
    }

    private static void stop() {
        send(-1, true);
        grabbedPos = null;
        desiredRange = -1;
    }

    private static void send(float range, boolean remove) {
        ClientPlayNetworking.send(new UpdateHandlePayload(range, remove, grabbedPos));
    }
}
