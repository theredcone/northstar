package com.northstar.zerog.mixin;

import com.northstar.zerog.physics.PhysicsStar;
import com.northstar.zerog.physics.SpherePhysicsObject;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import doctor4t.rfts.RFTS;
import doctor4t.rfts.cca.PocketStarPhysicsComponent;
import doctor4t.rfts.cca.RFTSComponents;
import doctor4t.rfts.cca.entity.ZeroGPlayerComponent;
import doctor4t.rfts.entity.PocketStarEntity;
import doctor4t.rfts.index.world.RFTSDimensions;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PocketStarEntity.class)
public abstract class PocketStarEntityMixin extends Entity implements PhysicsStar {
    @Unique
    private static final float NORTHSTAR$RADIUS = 2.0F / 16.0F;

    @Shadow(remap = false)
    @Final
    private Quaterniond previousChasingOrientation;
    @Shadow(remap = false)
    @Final
    private Quaterniond chasingOrientation;
    @Shadow(remap = false)
    @Final
    private Vector3d previousChasingPosition;
    @Shadow(remap = false)
    @Final
    private Vector3d chasingPosition;

    @Unique
    private SpherePhysicsObject northstar$body;
    @Unique
    private Vec3d northstar$launchVelocity;
    @Unique
    private boolean northstar$zeroG;
    @Unique
    private double northstar$targetX, northstar$targetY, northstar$targetZ;
    @Unique
    private int northstar$lerpSteps;
    @Unique
    private boolean northstar$renderReady;

    private PocketStarEntityMixin(EntityType<?> type, World world) {
        super(type, world);
    }

    @Override
    public boolean northstar$isZeroG() {
        return this.northstar$zeroG;
    }

    @Override
    public void northstar$setZeroG(boolean zeroG) {
        this.northstar$zeroG = zeroG;
    }

    @Override
    public void northstar$applyAirlockLift() {
        if (this.northstar$body != null && this.getWorld() instanceof ServerWorld world) {
            RigidBodyHandle handle = RigidBodyHandle.of(world, this.northstar$body);
            if (handle != null) {
                double vx = (world.random.nextDouble() - 0.5) * 0.8;
                double vz = (world.random.nextDouble() - 0.5) * 0.8;
                handle.addLinearAndAngularVelocity(
                        new Vector3d(vx, 1.4, vz),
                        new Vector3d(vx * 4.0, 0.5, vz * 4.0)
                );
            }
        }
    }

    @Inject(method = "impulse", at = @At("HEAD"), remap = false)
    private void northstar$storeThrow(Vec3d rotationVector, CallbackInfo ci) {
        this.northstar$launchVelocity = rotationVector.multiply(0.3);

        // inherit zero-g if thrown by a player who is currently in zero-g (or spawned in rfts:space)
        PlayerEntity thrower = this.getWorld().getClosestPlayer(this, 4.0);
        if (thrower != null) {
            ZeroGPlayerComponent zg = RFTSComponents.ZERO_G.getNullable(thrower);
            if (zg != null && zg.isInZeroG()) {
                this.northstar$zeroG = true;
            }
        }
        if (this.getWorld().getRegistryKey().equals(RFTSDimensions.SPACE) && thrower != null) {
            var space = RFTSComponents.SPACE.getNullable(thrower);
            if (space != null && space.isInSpace()) {
                this.northstar$zeroG = true;
            }
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/Entity;tick()V", shift = At.Shift.AFTER), cancellable = true)
    private void northstar$physicsTick(CallbackInfo ci) {
        if (this.getWorld() instanceof ServerWorld world) {
            this.northstar$serverTick(world);
        } else {
            this.northstar$clientTick();
        }
        ci.cancel();
    }

    @Unique
    private void northstar$serverTick(ServerWorld world) {
        PocketStarPhysicsComponent component = RFTSComponents.POCKET_STAR_PHYSICS.get(this);

        if (this.northstar$body == null || !this.northstar$body.isActive()) {
            SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(world);
            if (system == null) {
                return;
            }

            Pose3d pose = new Pose3d();
            pose.position().set(this.getX(), this.getY() + NORTHSTAR$RADIUS, this.getZ());
            Quaternionf saved = component.getOrientation();
            pose.orientation().set(saved.x, saved.y, saved.z, saved.w);

            this.northstar$body = new SpherePhysicsObject(pose, NORTHSTAR$RADIUS, 1);
            system.addObject(this.northstar$body);
            this.northstar$throwBody(world);
        }

        this.northstar$body.updatePose();

        Vector3dc pos = this.northstar$body.getPose().position();
        Quaterniondc orientation = this.northstar$body.getPose().orientation();

        this.setPosition(pos.x(), pos.y() - NORTHSTAR$RADIUS, pos.z());

        Quaternionf rotation = new Quaternionf((float) orientation.x(), (float) orientation.y(), (float) orientation.z(), (float) orientation.w());
        if (!rotation.equals(component.getOrientation(), 0.0001f)) {
            component.setOrientation(rotation);
        }

        RigidBodyHandle handle = RigidBodyHandle.of(world, this.northstar$body);
        if (handle != null) {
            if (this.northstar$zeroG) {
                // cancel 100% of gravity when star is in zero-g so it floats endlessly
                Vector3d antiGravity = DimensionPhysicsData.getGravity(world).mul(-1.0 / 20.0);
                handle.addLinearAndAngularVelocity(antiGravity, new Vector3d());
            } else if (world.getRegistryKey().getValue().equals(RFTS.id("janus"))) {
                double gravityScale = 0.35;
                Vector3d lift = DimensionPhysicsData.getGravity(world).mul(-(1.0 - gravityScale) / 20.0);
                handle.addLinearAndAngularVelocity(lift, new Vector3d());
            }
        }
    }

    @Unique
    private void northstar$throwBody(ServerWorld world) {
        Vec3d velocity = this.northstar$launchVelocity;
        if (velocity == null) {
            return;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(world, this.northstar$body);
        if (handle != null) {
            Vec3d spin = new Vec3d(0, 1, 0).crossProduct(velocity).multiply(0.15 / NORTHSTAR$RADIUS);
            handle.addLinearAndAngularVelocity(
                    new Vector3d(velocity.x, velocity.y, velocity.z).mul(20),
                    new Vector3d(spin.x, spin.y, spin.z).mul(20)
            );
        }

        this.northstar$launchVelocity = null;
    }

    @Override
    public void northstar$removeBody() {
        if (this.northstar$body != null && this.getWorld() instanceof ServerWorld world) {
            SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(world);
            if (system != null) {
                system.removeObject(this.northstar$body);
            }
        }
        this.northstar$body = null;
    }

    @Unique
    private void northstar$clientTick() {
        if (this.northstar$lerpSteps > 0) {
            double inverseLerpSteps = 1.0 / this.northstar$lerpSteps;
            this.setPosition(
                    MathHelper.lerp(inverseLerpSteps, this.getX(), this.northstar$targetX),
                    MathHelper.lerp(inverseLerpSteps, this.getY(), this.northstar$targetY),
                    MathHelper.lerp(inverseLerpSteps, this.getZ(), this.northstar$targetZ)
            );
            this.northstar$lerpSteps--;
        }

        this.previousChasingPosition.set(this.chasingPosition);
        this.previousChasingOrientation.set(this.chasingOrientation);

        this.chasingPosition.set(this.getX(), this.getY() + NORTHSTAR$RADIUS, this.getZ());
        this.chasingOrientation.set(RFTSComponents.POCKET_STAR_PHYSICS.get(this).getOrientation());

        if (!this.northstar$renderReady) {
            this.previousChasingPosition.set(this.chasingPosition);
            this.previousChasingOrientation.set(this.chasingOrientation);
            this.northstar$renderReady = true;
        }
    }

    @Override
    public void updateTrackedPositionAndAngles(double x, double y, double z, float yaw, float pitch, int interpolationSteps) {
        this.northstar$targetX = x;
        this.northstar$targetY = y;
        this.northstar$targetZ = z;
        this.northstar$lerpSteps = interpolationSteps;
    }
}
