package com.northstar.zerog;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.northstar.zerog.handle.ServerHandleHoldingHandler;
import com.northstar.zerog.init.NorthstarBlockEntities;
import com.northstar.zerog.init.NorthstarBlocks;
import com.northstar.zerog.init.NorthstarNetworking;
import com.northstar.zerog.physics.PhysicsStar;
import com.northstar.zerog.physics.SpherePhysicsObject;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.platform.SableEventPlatform;
import doctor4t.rfts.block_entity.AirlockBlockEntity;
import doctor4t.rfts.cca.RFTSComponents;
import doctor4t.rfts.cca.entity.PlayerSpaceComponent;
import doctor4t.rfts.cca.entity.ZeroGPlayerComponent;
import doctor4t.rfts.entity.PocketStarEntity;
import doctor4t.rfts.index.RFTSEntities;
import doctor4t.rfts.index.world.RFTSDimensions;
import doctor4t.rfts.networking.s2c.ZeroGPoseS2CPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class Northstar implements ModInitializer {
    public static final String MOD_ID = "northstar";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final Identifier CONFIGURATOR_ID = Identifier.of("rfts", "configurator");
    private static final double DEFAULT_TURN_SENSITIVITY = 35.0; // 35 = 0.035 internal
    private static final int TOGGLE_DELAY_TICKS = 40; // 2 seconds so walking past an airlock doesnt instantly yeet you

    private static final Map<UUID, Double> playerSensitivities = new HashMap<>();
    private static final Map<UUID, Integer> toggleTimers = new HashMap<>();
    private static final Map<UUID, Integer> exitTransitionTimers = new HashMap<>();
    private static final Map<UUID, Boolean> expectedZeroGState = new HashMap<>();
    private static final Map<UUID, Boolean> lastAutoZeroG = new HashMap<>();
    private static final Set<UUID> ignoreAirlocks = new HashSet<>();
    private static final Set<String> disabledAirlockBlocks = new HashSet<>();

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("northstar.json");

    private static void loadConfig() {
        if (!Files.exists(CONFIG_PATH)) {
            return;
        }
        try {
            String json = Files.readString(CONFIG_PATH);
            ConfigData data = GSON.fromJson(json, ConfigData.class);
            if (data != null) {
                playerSensitivities.clear();
                if (data.sensitivities != null) {
                    data.sensitivities.forEach((k, v) -> playerSensitivities.put(UUID.fromString(k), v));
                }
                ignoreAirlocks.clear();
                if (data.ignoredAirlockPlayers != null) {
                    data.ignoredAirlockPlayers.forEach(k -> ignoreAirlocks.add(UUID.fromString(k)));
                }
                disabledAirlockBlocks.clear();
                if (data.disabledAirlocks != null) {
                    disabledAirlockBlocks.addAll(data.disabledAirlocks);
                }
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load northstar.json", e);
        }
    }

    private static void saveConfig() {
        try {
            ConfigData data = new ConfigData();
            playerSensitivities.forEach((uuid, sens) -> data.sensitivities.put(uuid.toString(), sens));
            ignoreAirlocks.forEach(uuid -> data.ignoredAirlockPlayers.add(uuid.toString()));
            data.disabledAirlocks.addAll(disabledAirlockBlocks);
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH, GSON.toJson(data));
        } catch (Exception e) {
            LOGGER.error("Failed to save northstar.json", e);
        }
    }

    private static String posKey(World world, BlockPos pos) {
        return world.getRegistryKey().getValue() + ":" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    // finds both blocks of an airlock pair so clicking either door toggles the whole pair
    private static List<String> getAirlockPairKeys(World world, BlockPos clickedPos, AirlockBlockEntity airlock) {
        List<String> keys = new ArrayList<>();
        keys.add(posKey(world, clickedPos));

        Direction facing = airlock.getFacing();
        BlockPos.Mutable mutable = clickedPos.mutableCopy();
        for (int i = 1; i < 16; i++) {
            BlockPos forward = mutable.set(clickedPos).move(facing, i).toImmutable();
            if (world.getBlockEntity(forward) instanceof AirlockBlockEntity) {
                keys.add(posKey(world, forward));
                break;
            }
            BlockPos backward = mutable.set(clickedPos).move(facing, -i).toImmutable();
            if (world.getBlockEntity(backward) instanceof AirlockBlockEntity) {
                keys.add(posKey(world, backward));
                break;
            }
        }
        return keys;
    }

    // checks if the airlock the player just cycled has zero-g disabled via configurator
    private static boolean isNearDisabledAirlock(ServerPlayerEntity player) {
        if (disabledAirlockBlocks.isEmpty()) {
            return false;
        }
        World world = player.getWorld();
        List<BlockPos> searchCenters = new ArrayList<>();
        searchCenters.add(player.getBlockPos());

        // if the player is on a sable ship sublevel, convert their world pos into sublevel block coords
        var subLevel = Sable.HELPER.getContaining(world, player.getBlockPos());
        if (subLevel != null) {
            var pose = subLevel.logicalPose();
            var localPos = new Vector3d(player.getX(), player.getY(), player.getZ())
                    .sub(pose.position())
                    .rotate(pose.orientation().conjugate(new Quaterniond()));
            searchCenters.add(BlockPos.ofFloored(localPos.x, localPos.y, localPos.z));
        }

        AirlockBlockEntity closest = null;
        double bestDistSq = Double.MAX_VALUE;
        for (BlockPos searchCenter : searchCenters) {
            for (BlockPos pos : BlockPos.iterateOutwards(searchCenter, 8, 6, 8)) {
                BlockEntity be = world.getBlockEntity(pos);
                if (be instanceof AirlockBlockEntity airlock) {
                    double distSq = pos.getSquaredDistance(searchCenter);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        closest = airlock;
                    }
                }
            }
        }

        return closest != null && disabledAirlockBlocks.contains(posKey(world, closest.getPos()));
    }

    private static void tickZeroG(ServerPlayerEntity player) {
        ZeroGPlayerComponent zeroG = RFTSComponents.ZERO_G.getNullable(player);
        PlayerSpaceComponent space = RFTSComponents.SPACE.getNullable(player);
        if (zeroG == null || space == null) {
            return;
        }
        UUID uuid = player.getUuid();
        boolean currentZeroG = zeroG.isInZeroG();
// auto-toggle zero-g when in rfts:space and outside ship (Ambience.SPACE), plus dodge the vehicle spam bs
        boolean autoZeroG = player.getWorld().getRegistryKey().equals(RFTSDimensions.SPACE) && space.isInSpace();
        Boolean prevAutoZeroG = lastAutoZeroG.put(uuid, autoZeroG);
// if zero_g changed via /rfts:playerParameters, apply it instantly with no delay
        if (!player.hasVehicle() && expectedZeroGState.containsKey(uuid) && expectedZeroGState.get(uuid) != currentZeroG) {
            toggleTimers.remove(uuid);
            exitTransitionTimers.remove(uuid);
            if (currentZeroG) {
                Quaterniond currentLook = getUprightQuaternion(player);
                zeroG.setOrientation(currentLook);
                zeroG.setNetworkOrientation(currentLook);
                ServerPlayNetworking.send(player, new ZeroGPoseS2CPayload(player.getUuidAsString(), new Quaterniond(currentLook), new Vector3d(0)));
            }
        }
        expectedZeroGState.put(uuid, currentZeroG);
// trigger airlock transitions when ambience/dimension switches
        if (!player.hasVehicle() && !ignoreAirlocks.contains(uuid) && prevAutoZeroG != null && prevAutoZeroG != autoZeroG) {
            if (autoZeroG && !currentZeroG) {
                if (!isNearDisabledAirlock(player)) {
                    toggleTimers.put(uuid, 0);
                    exitTransitionTimers.remove(uuid);
                    toggleNearbyAirlockStars(player, true);
                }
            } else if (!autoZeroG && currentZeroG) {
                toggleTimers.remove(uuid);
                exitTransitionTimers.put(uuid, 0);
                toggleNearbyAirlockStars(player, false);
            }
        }
// wait 2 seconds as gravity leaks out before zero g kicks in
        if (toggleTimers.containsKey(uuid)) {
            if (ignoreAirlocks.contains(uuid) || !autoZeroG || player.hasVehicle()) {
                toggleTimers.remove(uuid);
            } else {
                int ticks = toggleTimers.get(uuid) + 1;
                double progress = Math.min(1.0, (double) ticks / TOGGLE_DELAY_TICKS);
                double leak = progress * progress * progress;
                var curVel = player.getVelocity();
                player.setVelocity(curVel.x, 0.008 + 0.045 * leak, curVel.z);
                player.velocityModified = true;
                player.fallDistance = 0.0F;
                if (ticks >= TOGGLE_DELAY_TICKS) {
                    toggleTimers.remove(uuid);
// offset +1.22Y once when switching from 1.8m standing to 0.6m zero-g hitbox so eye level stays locked
                    player.requestTeleport(player.getX(), player.getY() + 1.22, player.getZ());
                    Quaterniond currentLook = getUprightQuaternion(player);
                    zeroG.setOrientation(currentLook);
                    zeroG.setNetworkOrientation(currentLook);
                    zeroG.setAngularVelocity(new Vector3d(0));
                    zeroG.setVelocity(new Vector3d(player.getVelocity().x, Math.max(player.getVelocity().y, 0.035), player.getVelocity().z));
                    zeroG.setInZeroG(true);
                    expectedZeroGState.put(uuid, true);
                    ServerPlayNetworking.send(player, new ZeroGPoseS2CPayload(player.getUuidAsString(), new Quaterniond(currentLook), new Vector3d(0)));
                } else {
                    toggleTimers.put(uuid, ticks);
                }
            }
        }
        if (!zeroG.isInZeroG()) {
            return;
        }
        Vector3d vel = zeroG.getVelocity();
        Vector3d angVel = zeroG.getAngularVelocity();
        Quaterniond orientation = zeroG.getOrientation();
// brake when stabilizing, otherwise light drag
        if (zeroG.isStabilizing()) {
            angVel.mul(0.70);
            vel.mul(0.90);
            if (angVel.lengthSquared() < 1e-7) angVel.zero();
            if (vel.lengthSquared() < 1e-7) vel.zero();
        } else {
            angVel.mul(0.80);
            vel.mul(0.995);
        }
// spin the stupid quaternion from mouse velocity (divide by 1000 so 35 = 0.035)
        double sens = playerSensitivities.getOrDefault(uuid, DEFAULT_TURN_SENSITIVITY) / 1000.0;
        double angle = angVel.length() * sens;
        if (angle > 1e-6) {
            Vector3d axis = new Vector3d(angVel).normalize();
            Quaterniond deltaRot = new Quaterniond().rotateAxis(angle, axis.x, axis.y, axis.z);
            deltaRot.mul(orientation).normalize();
            orientation.set(deltaRot);
        }
// smooth 2-second re-entry back to normal gravity (preserves exact yaw/pitch with zero snap)
        if (exitTransitionTimers.containsKey(uuid)) {
            int exitTicks = exitTransitionTimers.get(uuid) + 1;
            double progress = Math.min(1.0, (double) exitTicks / TOGGLE_DELAY_TICKS);
            double smooth = progress * progress * (3.0 - 2.0 * progress);
            Vector3d currentUp = orientation.transform(new Vector3d(0, 1, 0));
            Vector3d worldUp = new Vector3d(0, 1, 0);
            Quaterniond leveled = new Quaterniond(orientation);
            if (currentUp.distanceSquared(worldUp) > 1e-6) {
                Quaterniond levelFix = new Quaterniond().rotateTo(currentUp, worldUp);
                leveled = new Quaterniond(levelFix).mul(orientation).normalize();
                orientation.slerp(leveled, 0.06 + smooth * 0.28).normalize();
            }
            vel.mul(0.94);
            vel.y -= 0.045 * smooth;
            if (exitTicks >= TOGGLE_DELAY_TICKS) {
                exitTransitionTimers.remove(uuid);
                zeroG.setOrientation(leveled);
                zeroG.setNetworkOrientation(leveled);
                zeroG.setAngularVelocity(new Vector3d(0));
                zeroG.setVelocity(new Vector3d(0));
                zeroG.setInZeroG(false);
                expectedZeroGState.put(uuid, false);
                player.fallDistance = 0.0F;
                return;
            } else {
                exitTransitionTimers.put(uuid, exitTicks);
            }
        }
// push player with thruster vel
        if (!ServerHandleHoldingHandler.isHolding(player)) {
            player.setVelocity(vel.x, vel.y, vel.z);
            player.velocityModified = true;
        }

        player.fallDistance = 0.0F;
// sync pose back to client and nearby players
        ZeroGPoseS2CPayload payload = new ZeroGPoseS2CPayload(
                player.getUuidAsString(),
                new Quaterniond(orientation),
                new Vector3d(zeroG.getLatestLinearImpulse())
        );
        ServerPlayNetworking.send(player, payload);
        for (ServerPlayerEntity tracker : PlayerLookup.tracking(player)) {
            if (tracker != player) {
                ServerPlayNetworking.send(tracker, payload);
            }
        }
    }

    // what the fuck does any of this do
    private static void toggleNearbyAirlockStars(ServerPlayerEntity player, boolean zeroGState) {
        var world = player.getServerWorld();
        for (PocketStarEntity star : world.getEntitiesByType(
                RFTSEntities.POCKET_STAR,
                player.getBoundingBox().expand(8.0),
                e -> !e.isRemoved()
        )) {
            if (star instanceof PhysicsStar physicsStar) {
                physicsStar.northstar$setZeroG(zeroGState);
                if (zeroGState) {
                    physicsStar.northstar$applyAirlockLift();
                }
            }
        }
    }

    private static Quaterniond getUprightQuaternion(ServerPlayerEntity player) {
        return new Quaterniond().rotationYXZ(
                Math.toRadians(180.0F - player.getYaw()),
                Math.toRadians(-player.getPitch()),
                0.0
        );
    }

    public static Identifier id(String path) {
        return Identifier.of(MOD_ID, path);
    }

    @Override
    public void onInitialize() {
        loadConfig();

        ServerLifecycleEvents.SERVER_STARTING.register(server -> loadConfig());

        Identifier priorityPhase = Identifier.of(MOD_ID, "early_use_block");
        UseBlockCallback.EVENT.addPhaseOrdering(priorityPhase, Event.DEFAULT_PHASE);

        NorthstarBlocks.init();
        NorthstarBlockEntities.init();
        NorthstarNetworking.init();

        UseBlockCallback.EVENT.register(priorityPhase, (player, world, hand, hitResult) -> {
            ItemStack stack = player.getStackInHand(hand);
            if (!player.isSneaking() || !Registries.ITEM.getId(stack.getItem()).equals(CONFIGURATOR_ID)) {
                return ActionResult.PASS;
            }

            // check the clicked block and up to 5 blocks below it (since upper door blocks dont hold the block entity)
            BlockPos hitPos = hitResult.getBlockPos();
            AirlockBlockEntity foundAirlock = null;
            BlockPos foundPos = hitPos;
            for (int dy = 0; dy <= 5; dy++) {
                BlockPos check = hitPos.down(dy);
                if (world.getBlockEntity(check) instanceof AirlockBlockEntity airlock) {
                    foundAirlock = airlock;
                    foundPos = check;
                    break;
                }
            }
// i am so tired
// claude generate me a minecraft space mod make no mistakes

            if (foundAirlock == null) {
                return ActionResult.PASS;
            }

            if (!world.isClient) {
                List<String> pairKeys = getAirlockPairKeys(world, foundPos, foundAirlock);
                boolean nowDisabled = !disabledAirlockBlocks.contains(pairKeys.get(0));
                if (nowDisabled) {
                    disabledAirlockBlocks.addAll(pairKeys);
                } else {
                    pairKeys.forEach(disabledAirlockBlocks::remove);
                }
                saveConfig();
                player.sendMessage(Text.literal("Airlock Zero-G: " + (nowDisabled ? "DISABLED" : "ENABLED")), true);
            }
            return ActionResult.SUCCESS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                tickZeroG(player);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            ZeroGPlayerComponent zeroG = RFTSComponents.ZERO_G.getNullable(player);
            if (zeroG != null && zeroG.isInZeroG()) {
                Quaterniond currentLook = getUprightQuaternion(player);
                zeroG.setOrientation(currentLook);
                zeroG.setNetworkOrientation(currentLook);
                zeroG.setAngularVelocity(new Vector3d(0));
                ServerPlayNetworking.send(player, new ZeroGPoseS2CPayload(player.getUuidAsString(), new Quaterniond(currentLook), new Vector3d(0)));
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUuid();
            toggleTimers.remove(id);
            exitTransitionTimers.remove(id);
            expectedZeroGState.remove(id);
            lastAutoZeroG.remove(id);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            if (entity instanceof PhysicsStar star) {
                star.northstar$removeBody();
            }
        });
        SableEventPlatform.INSTANCE.onPostPhysicsTick(SpherePhysicsObject::solveAll);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(CommandManager.literal("rfts:northstar")
                    .then(CommandManager.literal("sensitivity")
                            .then(CommandManager.literal("set")
                                    .then(CommandManager.argument("value", DoubleArgumentType.doubleArg(1.0, 200.0))
                                            .executes(ctx -> {
                                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                                double val = DoubleArgumentType.getDouble(ctx, "value");
                                                playerSensitivities.put(player.getUuid(), val);
                                                saveConfig();
                                                ctx.getSource().sendFeedback(() -> Text.literal("Zero-G sensitivity set to " + val), false);
                                                return 1;
                                            })))
                            .then(CommandManager.literal("get")
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        double val = playerSensitivities.getOrDefault(player.getUuid(), DEFAULT_TURN_SENSITIVITY);
                                        ctx.getSource().sendFeedback(() -> Text.literal("Current Zero-G sensitivity: " + val), false);
                                        return 1;
                                    }))
                            .then(CommandManager.literal("reset")
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        playerSensitivities.remove(player.getUuid());
                                        saveConfig();
                                        ctx.getSource().sendFeedback(() -> Text.literal("Zero-G sensitivity reset to " + DEFAULT_TURN_SENSITIVITY), false);
                                        return 1;
                                    })))
                    .then(CommandManager.literal("airlocks")
                            .executes(ctx -> {
                                ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                UUID id = player.getUuid();
                                boolean nowAffected = ignoreAirlocks.remove(id);
                                if (!nowAffected) {
                                    ignoreAirlocks.add(id);
                                    toggleTimers.remove(id);
                                    exitTransitionTimers.remove(id);
                                }
                                saveConfig();
                                ctx.getSource().sendFeedback(() -> Text.literal("Airlock zero-G toggle: " + (nowAffected ? "ENABLED" : "DISABLED")), false);
                                return 1;
                            })
                            .then(CommandManager.argument("enabled", BoolArgumentType.bool())
                                    .executes(ctx -> {
                                        ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                                        UUID id = player.getUuid();
                                        boolean enabled = BoolArgumentType.getBool(ctx, "enabled");
                                        if (enabled) {
                                            ignoreAirlocks.remove(id);
                                        } else {
                                            ignoreAirlocks.add(id);
                                            toggleTimers.remove(id);
                                            exitTransitionTimers.remove(id);
                                        }
                                        saveConfig();
                                        ctx.getSource().sendFeedback(() -> Text.literal("Airlock zero-G toggle: " + (enabled ? "ENABLED" : "DISABLED")), false);
                                        return 1;
                                    }))));
        });
        LOGGER.info("Northstar initialized");
    }

    private static class ConfigData {
        Map<String, Double> sensitivities = new HashMap<>();
        List<String> ignoredAirlockPlayers = new ArrayList<>();
        List<String> disabledAirlocks = new ArrayList<>();
    }
}
