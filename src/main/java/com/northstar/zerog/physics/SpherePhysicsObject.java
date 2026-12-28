package com.northstar.zerog.physics;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.physics.object.box.BoxPhysicsObject;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.List;

public class SpherePhysicsObject extends BoxPhysicsObject {
    private static final double CORE = 0.05;
    private static final double RESTITUTION = 0.4;
    private static final double BOUNCE_SPEED = 2.0;
    private static final double ROLLING_DRAG = 0.98;

    private final double radius;

    public SpherePhysicsObject(Pose3dc pose, double radius, double mass) {
        super(pose, new Vector3d(CORE, CORE, CORE), mass);
        this.radius = radius;
    }

    public static void solveAll(SubLevelPhysicsSystem system, double timeStep) {
        List<SpherePhysicsObject> spheres = new ArrayList<>();

        for (Object object : system.getArbitraryObjects()) {
            if (object instanceof SpherePhysicsObject sphere && sphere.isActive()) {
                spheres.add(sphere);
            }
        }

        ServerWorld world = system.getLevel();

        for (int i = 0; i < spheres.size(); i++) {
            for (int j = i + 1; j < spheres.size(); j++) {
                collide(world, spheres.get(i), spheres.get(j));
            }
        }

        for (SpherePhysicsObject sphere : spheres) {
            sphere.collideWithBlocks(world, timeStep);
        }
    }

    private static void collide(ServerWorld world, SpherePhysicsObject objectA, SpherePhysicsObject objectB) {
        Vec3d centerA = objectA.center();
        Vec3d centerB = objectB.center();
        Vec3d delta = centerA.subtract(centerB);
        double distance = delta.length();
        double depth = objectA.radius + objectB.radius - distance;

        if (depth <= 0 || distance < 0.000001) {
            return;
        }

        RigidBodyHandle handleA = RigidBodyHandle.of(world, objectA);
        RigidBodyHandle handleB = RigidBodyHandle.of(world, objectB);

        if (handleA == null || handleB == null) {
            return;
        }

        Vec3d normalized = delta.multiply(1.0 / distance);
        double inverseMassA = 1.0 / objectA.getMass();
        double inverseMassB = 1.0 / objectB.getMass();
        double sum = inverseMassA + inverseMassB;

        objectA.moveTo(handleA, centerA.add(normalized.multiply(depth * inverseMassA / sum)));
        objectB.moveTo(handleB, centerB.subtract(normalized.multiply(depth * inverseMassB / sum)));

        double into = velocity(handleA).subtract(velocity(handleB)).dotProduct(normalized);

        if (into >= 0) {
            return;
        }

        double bounce = into < -BOUNCE_SPEED ? RESTITUTION : 0;
        double impulse = -into * (1 + bounce) / sum;

        addVelocity(handleA, normalized.multiply(impulse * inverseMassA), Vec3d.ZERO);
        addVelocity(handleB, normalized.multiply(-impulse * inverseMassB), Vec3d.ZERO);
    }

    private static Vec3d velocity(RigidBodyHandle handle) {
        Vector3d velocity = handle.getLinearVelocity(new Vector3d());
        return new Vec3d(velocity.x, velocity.y, velocity.z);
    }

    private static void addVelocity(RigidBodyHandle handle, Vec3d linear, Vec3d angular) {
        handle.addLinearAndAngularVelocity(new Vector3d(linear.x, linear.y, linear.z), new Vector3d(angular.x, angular.y, angular.z));
    }

    private static void push(Contact contact, Vec3d impulse) {
        if (contact.structure() == null) {
            return;
        }

        RigidBodyHandle handle = RigidBodyHandle.of(contact.structure());

        if (handle == null) {
            return;
        }

        handle.applyImpulseAtPoint(contact.localPoint(), contact.structure().logicalPose().transformNormalInverse(impulse));
    }

    @Override
    public void getBoundingBox(BoundingBox3d dest) {
        Vector3dc position = getPose().position();
        dest.set(position.x(), position.y(), position.z(), position.x(), position.y(), position.z());
        dest.expand(radius);
    }

    private Vec3d center() {
        updatePose();
        Vector3dc position = getPose().position();
        return new Vec3d(position.x(), position.y(), position.z());
    }

    private void moveTo(RigidBodyHandle handle, Vec3d center) {
        handle.teleport(new Vector3d(center.x, center.y, center.z), getPose().orientation());
        updatePose();
    }

    private void collideWithBlocks(ServerWorld world, double timeStep) {
        RigidBodyHandle handle = RigidBodyHandle.of(world, this);

        if (handle == null) {
            return;
        }

        Vec3d center = center();
        Vec3d start = velocity(handle);
        Vec3d velocity = start;
        Vec3d surface = Vec3d.ZERO;
        Vec3d normal = null;

        for (int i = 0; i < 4; i++) {
            Contact contact = deepestContact(world, center);

            if (contact == null) {
                break;
            }

            normal = contact.normal();
            center = center.add(normal.multiply(contact.depth()));
            surface = contact.structure() == null ? Vec3d.ZERO : Sable.HELPER.getVelocity(world, contact.structure(), contact.localPoint());

            double into = velocity.subtract(surface).dotProduct(normal);

            if (into < 0) {
                double bounce = into < -BOUNCE_SPEED ? RESTITUTION : 0;
                double change = -into * (1 + bounce);

                velocity = velocity.add(normal.multiply(change));

                push(contact, normal.multiply(-change * getMass()));
            }
        }

        if (normal == null) {
            return;
        }

        Vec3d relative = velocity.subtract(surface).multiply(Math.pow(ROLLING_DRAG, timeStep * 20));
        velocity = surface.add(relative);

        Vec3d targetSpin = normal.crossProduct(relative).multiply(1.0 / radius);
        Vector3d spin = handle.getAngularVelocity(new Vector3d());

        moveTo(handle, center);
        addVelocity(handle, velocity.subtract(start), targetSpin.subtract(spin.x, spin.y, spin.z));
    }

    private Contact deepestContact(ServerWorld world, Vec3d center) {
        Contact best = blockContact(world, center, null);

        BoundingBox3d bounds = new BoundingBox3d(
                center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius
        );

        for (SubLevel subLevel : Sable.HELPER.getAllIntersecting(world, bounds)) {
            if (!(subLevel instanceof ServerSubLevel structure)) {
                continue;
            }

            Pose3dc pose = structure.logicalPose();
            Contact local = blockContact(world, pose.transformPositionInverse(center), structure);

            if (local != null && (best == null || local.depth() > best.depth())) {
                best = new Contact(pose.transformNormal(local.normal()), local.depth(), structure, local.localPoint());
            }
        }

        return best;
    }

    private Contact blockContact(ServerWorld world, Vec3d center, ServerSubLevel structure) {
        Contact best = null;

        for (VoxelShape shape : world.getBlockCollisions(null, new Box(center, center).expand(radius))) {
            for (Box box : shape.getBoundingBoxes()) {
                Contact contact = contact(box, center);

                if (contact == null || (best != null && contact.depth() <= best.depth())) {
                    continue;
                }

                Vec3d point = structure == null ? null : center.subtract(contact.normal().multiply(radius));
                best = new Contact(contact.normal(), contact.depth(), structure, point);
            }
        }

        return best;
    }

    private Contact contact(Box box, Vec3d center) {
        Vec3d closest = new Vec3d(
                MathHelper.clamp(center.x, box.minX, box.maxX),
                MathHelper.clamp(center.y, box.minY, box.maxY),
                MathHelper.clamp(center.z, box.minZ, box.maxZ)
        );

        Vec3d delta = center.subtract(closest);
        double distance = delta.length();

        if (distance > 0.000001) {
            if (distance >= radius - 0.000001) {
                return null;
            }

            return new Contact(delta.multiply(1.0 / distance), radius - distance, null, null);
        }

        double[] faces = {
                center.x - box.minX, box.maxX - center.x,
                center.y - box.minY, box.maxY - center.y,
                center.z - box.minZ, box.maxZ - center.z
        };

        Direction[] directions = {
                Direction.WEST, Direction.EAST,
                Direction.DOWN, Direction.UP,
                Direction.NORTH, Direction.SOUTH
        };

        int nearest = 0;

        for (int i = 1; i < 6; i++) {
            if (faces[i] < faces[nearest]) nearest = i;
        }

        return new Contact(Vec3d.of(directions[nearest].getVector()), faces[nearest] + radius, null, null);
    }

    private record Contact(Vec3d normal, double depth, ServerSubLevel structure, Vec3d localPoint) {
    }
}
