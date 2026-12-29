package com.northstar.zerog.block;

import com.northstar.zerog.init.NorthstarBlockEntities;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor;
import dev.ryanhcode.sable.api.physics.constraint.ConstraintJointAxis;
import dev.ryanhcode.sable.api.physics.constraint.FreeConstraintConfiguration;
import dev.ryanhcode.sable.api.physics.constraint.PhysicsConstraintHandle;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.mixinterface.plot.SubLevelContainerHolder;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import doctor4t.rfts.cca.RFTSComponents;
import doctor4t.rfts.cca.entity.ZeroGPlayerComponent;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class HandleBlockEntity extends BlockEntity implements BlockEntitySubLevelActor {
    public static final double MAX_HANDLE_RANGE = 5.0;
    private static final double MAX_FORCE = 120.0;

    private final Map<UUID, HandleConstraint> players = new HashMap<>();

    public HandleBlockEntity(BlockPos pos, BlockState state) {
        super(NorthstarBlockEntities.HANDLE_ENTITY, pos, state);
    }

    public boolean hasPlayer() {
        return !players.isEmpty();
    }

    public void checkPlayers() {
        if (world == null) return;

        for (Iterator<Map.Entry<UUID, HandleConstraint>> it = players.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, HandleConstraint> entry = it.next();
            PlayerEntity player = world.getPlayerByUuid(entry.getKey());
            HandleConstraint constraint = entry.getValue();

            if (player == null || player.isDead()) {
                constraint.removeJoint();
                it.remove();
                markDirty();
            } else if (!constraint.hasJoint() && MathHelper.approximatelyEquals(-1.0F, constraint.scrollDistance)) {
                player.onLanding();
            }
        }
    }

    public void trackZeroGPlayers() {
        if (world == null) return;

        for (HandleConstraint constraint : players.values()) {
            constraint.trackZeroG();
        }
    }

    @Override
    public void sable$physicsTick(ServerSubLevel subLevel, RigidBodyHandle handle, double timeStep) {
        checkPlayers();

        for (HandleConstraint constraint : players.values()) {
            constraint.physicsTick(subLevel);
        }
    }

    public void startGrabbingServer(UUID player, float desiredRange) {
        HandleConstraint existing = players.get(player);

        if (existing != null) {
            existing.setScrollDistance(desiredRange);
            return;
        }

        players.put(player, new HandleConstraint(player, desiredRange));

        markDirty();
    }

    public void stopGrabbingServer(UUID player) {
        HandleConstraint constraint = players.remove(player);
        markDirty();
        if (constraint != null) constraint.removeJoint();
    }

    @Override
    public void markRemoved() {
        players.values().forEach(HandleConstraint::removeJoint);
        players.clear();

        super.markRemoved();
    }

    public Vector3d getGrabCenter() {
        Direction facing = getCachedState().get(HandleBlock.FACING);

        return JOMLConversion.atCenterOf(getPos()).fma(-(0.5 - 5.0 / 16.0), JOMLConversion.atLowerCornerOf(facing.getVector()));
    }

    private class HandleConstraint {
        private static final double DAMPING = 30.0;
        private static final double STIFFNESS = 240.0;

        private final UUID playerId;
        private float scrollDistance;
        @Nullable
        private Vector3d lastPos;
        @Nullable
        private PhysicsConstraintHandle constraintHandle;

        private HandleConstraint(UUID playerId, float scrollDistance) {
            this.playerId = playerId;
            this.scrollDistance = scrollDistance;
        }

        private void trackZeroG() {
            PlayerEntity player = world.getPlayerByUuid(playerId);
            if (player == null) return;

            ZeroGPlayerComponent zeroG = RFTSComponents.ZERO_G.getNullable(player);

            if (zeroG == null || !zeroG.isInZeroG()) {
                lastPos = null;
                return;
            }

            Vector3d pos = new Vector3d(player.getX(), player.getY(), player.getZ());

            if (lastPos != null) {
                zeroG.getVelocity().lerp(pos.sub(lastPos, new Vector3d()), 0.5);
            }

            lastPos = pos;
            player.onLanding();
        }

        private void physicsTick(ServerSubLevel subLevel) {
            removeJoint();

            PlayerEntity player = world.getPlayerByUuid(playerId);

            if (player == null) return;

            if (!player.isOnGround() && !player.isTouchingWater() && !player.getAbilities().flying && !player.isClimbing()) {
                return;
            }

            SubLevel standingOn = Sable.HELPER.getTrackingSubLevel(player);
            if (standingOn == subLevel) return;

            Vector3d goal = JOMLConversion.toJOML(player.getEyePos().add(player.getRotationVector().multiply(Math.max(2.0, scrollDistance))));
            Vector3d grabPoint = getGrabCenter();

            double validRange = player.getBlockInteractionRange() + 2.0;
            double distanceSq = Sable.HELPER.distanceSquaredWithSubLevels(world, goal, grabPoint);

            if (MathHelper.approximatelyEquals(-1.0F, scrollDistance) || distanceSq > validRange * validRange) {
                return;
            }

            SubLevelContainer rawContainer = ((SubLevelContainerHolder) subLevel.getLevel()).sable$getPlotContainer();

            if (!(rawContainer instanceof ServerSubLevelContainer container)) return;
            SubLevelPhysicsSystem physics = container.physicsSystem();

            constraintHandle = physics.getPipeline().addConstraint(null, subLevel, new FreeConstraintConfiguration(goal, grabPoint, new Quaterniond()));

            for (ConstraintJointAxis axis : ConstraintJointAxis.LINEAR) {
                constraintHandle.setMotor(axis, 0.0, STIFFNESS, DAMPING, true, MAX_FORCE);
            }

            for (ConstraintJointAxis axis : ConstraintJointAxis.ANGULAR) {
                constraintHandle.setMotor(axis, 0.0, 0.0, 4.5, true, MAX_FORCE);
            }
        }

        private boolean hasJoint() {
            return constraintHandle != null;
        }

        private void removeJoint() {
            if (constraintHandle != null) {
                constraintHandle.remove();
                constraintHandle = null;
            }
        }

        private void setScrollDistance(float desiredRange) {
            scrollDistance = Math.min(desiredRange, 2.5F);
        }
    }
}
