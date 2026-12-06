package dev.logicguard;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import dev.logicguard.command.LogicGuardCommand;
import dev.logicguard.data.PlayerData;
import dev.logicguard.data.PlayerDataManager;
import dev.logicguard.listener.PlayerLifecycleListener;
import dev.logicguard.movement.MovementEngine;
import dev.logicguard.movement.EnforcementPolicy;
import dev.logicguard.movement.MovementEnvironment;
import dev.logicguard.packet.LogicPacketListener;
import dev.logicguard.packet.PacketChecksConfig;
import dev.logicguard.packet.PacketInvariantState;
import dev.logicguard.packet.PacketObservation;
import dev.logicguard.packet.TeleportAckTracker;
import dev.logicguard.packet.TeleportPacketSendListener;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class LogicGuard extends JavaPlugin {
    private static final int OBSERVATION_QUEUE_CAPACITY = 16384;

    private final PlayerDataManager dataManager = new PlayerDataManager();
    private final ArrayBlockingQueue<PacketObservation> observations =
            new ArrayBlockingQueue<>(OBSERVATION_QUEUE_CAPACITY);
    private final Map<UUID, PacketInvariantState> packetStates = new ConcurrentHashMap<>();
    private final Map<UUID, TeleportAckTracker> teleportAckStates = new ConcurrentHashMap<>();
    private final AtomicLong droppedObservations = new AtomicLong();
    private LogicPacketListener packetListener;
    private PacketListenerCommon registeredPacketListener;
    private TeleportPacketSendListener teleportPacketSendListener;
    private PacketListenerCommon registeredTeleportSendListener;
    private volatile PacketChecksConfig packetChecksConfig = new PacketChecksConfig(
            true, true, true, true, true, true, true, true, true, 30_000_000.0, 90.001);

    @Override
    public void onEnable() {
        saveDefaultConfig();
        refreshPacketChecksConfig();
        if (isSetbackEnforcementEnabled()) {
            getLogger().warning("Movement setbacks are explicitly enabled. Validate this build on a staging server "
                    + "with your full plugin stack before production use; movement parity is not complete.");
        } else {
            getLogger().info("Movement checks are observe-only. Automatic setbacks are disabled by default.");
        }
        if (!Bukkit.getPluginManager().isPluginEnabled("packetevents")) {
            getLogger().severe("PacketEvents is required. Install PacketEvents 2.14.0 or newer with 1.21.11 support.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Bukkit.getPluginManager().registerEvents(new PlayerLifecycleListener(this, dataManager), this);
        getCommand("logicguard").setExecutor(new LogicGuardCommand(this));

        for (Player player : Bukkit.getOnlinePlayers()) {
            dataManager.join(player);
            registerPacketState(player);
        }

        if (PacketEvents.getAPI() == null) {
            getLogger().severe("PacketEvents API is not initialized. LogicGuard cannot inspect raw packets.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        packetListener = new LogicPacketListener(this);
        try {
            registeredPacketListener = PacketEvents.getAPI().getEventManager()
                    .registerListener(packetListener);
            teleportPacketSendListener = new TeleportPacketSendListener(this);
            registeredTeleportSendListener = PacketEvents.getAPI().getEventManager()
                    .registerListener(teleportPacketSendListener);
        } catch (RuntimeException exception) {
            getLogger().severe("Could not register PacketEvents listeners: " + exception.getMessage());
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Bukkit.getScheduler().runTaskTimer(this, this::processObservations,
                1L, 1L);
        getLogger().info("LogicGuard 2.1.0 enabled. PacketEvents packet validation is active.");
    }

    @Override
    public void onDisable() {
        if (PacketEvents.getAPI() != null) {
            if (registeredPacketListener != null) {
                PacketEvents.getAPI().getEventManager().unregisterListener(registeredPacketListener);
            }
            if (registeredTeleportSendListener != null) {
                PacketEvents.getAPI().getEventManager().unregisterListener(registeredTeleportSendListener);
            }
        }
        observations.clear();
        packetStates.clear();
        teleportAckStates.clear();
        getLogger().info("LogicGuard disabled.");
    }

    public PacketInvariantState packetState(UUID uuid) {
        return packetStates.computeIfAbsent(uuid, ignored -> new PacketInvariantState());
    }

    public PacketChecksConfig packetChecksConfig() {
        return packetChecksConfig;
    }

    public TeleportAckTracker teleportAckState(UUID uuid) {
        return teleportAckStates.computeIfAbsent(uuid, ignored -> new TeleportAckTracker());
    }

    public void refreshPacketChecksConfig() {
        packetChecksConfig = new PacketChecksConfig(
                getConfig().getBoolean("logic.enabled", true),
                getConfig().getBoolean("logic.held-slot.enabled", true),
                getConfig().getBoolean("logic.held-slot.cancel-impossible-packets", true),
                getConfig().getBoolean("logic.entity-action.enabled", true),
                getConfig().getBoolean("logic.entity-action.cancel-duplicate-sprint-sneak-transitions", true),
                getConfig().getBoolean("logic.teleport-ack.enabled", true),
                getConfig().getBoolean("logic.teleport-ack.cancel-unexpected-confirmations", true),
                getConfig().getBoolean("logic.movement-packet.enabled", true),
                getConfig().getBoolean("logic.movement-packet.cancel-invalid-packets", true),
                finiteConfig("logic.movement-packet.max-absolute-coordinate", 30_000_000.0, 1.0, 30_000_000.0),
                finiteConfig("logic.movement-packet.max-absolute-pitch", 90.001, 1.0, 90.001));
    }

    public void registerPacketState(Player player) {
        packetStates.put(player.getUniqueId(), new PacketInvariantState(
                player.getInventory().getHeldItemSlot(), player.isSprinting(), player.isSneaking()));
    }

    public void removePacketState(UUID uuid) {
        packetStates.remove(uuid);
        teleportAckStates.remove(uuid);
    }

    public void offerPacketObservation(PacketObservation observation) {
        if (!observations.offer(observation)) {
            droppedObservations.incrementAndGet();
        }
    }

    public int dataSize() {
        return dataManager.size();
    }

    public int packetQueueSize() {
        return observations.size();
    }

    public long droppedObservations() {
        return droppedObservations.get();
    }

    /**
     * Setbacks require two explicit configuration switches. Missing or invalid enforcement
     * modes fail closed to observation-only, including on upgrades from older configs.
     */
    public boolean isSetbackEnforcementEnabled() {
        return EnforcementPolicy.setbacksEnabled(
                getConfig().getString("movement.enforcement-mode", "observe"),
                getConfig().getBoolean("setback.enabled", false));
    }

    private void processObservations() {
        int limit = Math.max(32, Math.min(8192,
                getConfig().getInt("movement.max-packets-processed-per-tick", 512)));
        for (int i = 0; i < limit; i++) {
            PacketObservation observation = observations.poll();
            if (observation == null) {
                return;
            }
            Player player = Bukkit.getPlayer(observation.playerId());
            if (player == null || !player.isOnline()) {
                continue;
            }
            PlayerData data = dataManager.get(player);

            if (observation.type() == PacketObservation.Type.LOGIC_VIOLATION) {
                report(player, data, observation.check(), observation.detail());
            } else if (observation.type() == PacketObservation.Type.INPUT) {
                data.recordMovementInput(observation.input(), observation.timestampNanos());
            } else if (observation.type() == PacketObservation.Type.ROTATION) {
                data.recordRotation(observation.yaw(), observation.pitch(), observation.timestampNanos());
            } else {
                processMovement(player, data, observation);
            }
        }
    }

    private void processMovement(Player player, PlayerData data, PacketObservation observation) {
        if (!getConfig().getBoolean("movement.enabled", true)) {
            return;
        }
        long nowNanos = observation.timestampNanos();
        MovementEngine.Position candidate = new MovementEngine.Position(
                observation.x(), observation.y(), observation.z());
        // Ignore queued packets that predate a teleport/respawn reset.
        if (nowNanos <= data.lastPacketNanos()) {
            return;
        }
        if (data.inGrace(nowNanos)) {
            data.observeDuringGrace(candidate, nowNanos);
            return;
        }

        Location current = player.getLocation();
        if (current.getWorld() == null) {
            return;
        }
        MovementEngine.Position previous = data.lastPacketPosition();
        if (previous == null || !candidate.isFinite()) {
            data.reset(current, 500);
            report(player, data, "MovementPacket", "invalid movement baseline");
            return;
        }

        if (isExempt(player)) {
            Location exemptPosition = new Location(current.getWorld(), observation.x(), observation.y(),
                    observation.z(), observation.hasRotation() ? observation.yaw() : current.getYaw(),
                    observation.hasRotation() ? observation.pitch() : current.getPitch());
            data.accept(candidate, nowNanos, exemptPosition);
            data.setMotionState(MovementEngine.MotionState.initial());
            data.clearMovementViolations();
            return;
        }

        PotionEffect speed = player.getPotionEffect(PotionEffectType.SPEED);
        PotionEffect jump = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        int speedAmp = speed == null ? -1 : speed.getAmplifier();
        int jumpAmp = jump == null ? -1 : jump.getAmplifier();
        double yaw = observation.hasRotation() ? observation.yaw() : data.yaw();
        MovementEngine.Context context = movementContext(player, yaw, speedAmp, jumpAmp);
        MovementEngine.Settings settings = movementSettings();
        MovementEngine.CollisionResolver resolver = collisionResolver(player, current);
        MovementEngine.Input input = data.movementInput(nowNanos);
        long elapsed = Math.max(0, nowNanos - data.lastPacketNanos());
        MovementEngine.Verdict verdict = data.predictionReconciler().reconcileAll(
                previous, candidate, elapsed, input, context, settings, resolver,
                state -> MovementEngine.evaluateAll(previous, candidate, state, elapsed, input,
                        context, settings, resolver));

        if (!verdict.suspicious() && getConfig().getBoolean("collision.endpoint-check-enabled", true)
                && endsInsideCollision(player, candidate)) {
            verdict = new MovementEngine.Verdict(true, "collision-endpoint", 1.0, 0.0,
                    verdict.elapsedSeconds(), verdict.nextMotion());
        }

        double simulationThreshold = finiteConfig("movement.simulation.threshold", 0.001, 0.000001, 1.0);
        double offset = verdict.observed();
        boolean simulationFlag = Double.isFinite(offset) && offset >= simulationThreshold;
        boolean suspicious = verdict.suspicious() || simulationFlag;

        if (suspicious) {
            long nowMillis = System.currentTimeMillis();
            long decayMillis = getConfig().getLong("movement.violation-decay-seconds", 4) * 1000L;
            if (nowMillis - data.lastViolationMillis() > decayMillis) {
                data.clearMovementViolations();
            }
            data.addMovementViolation(nowMillis);

            double maxCeiling = finiteConfig("movement.simulation.max-ceiling", 4.0, 0.001, 100.0);
            double advantage = data.addSimulationAdvantage(offset, maxCeiling);
            double immediateThreshold = finiteConfig(
                    "movement.simulation.immediate-setback-threshold", 0.1, 0.001, 10.0);
            double maxAdvantage = finiteConfig("movement.simulation.max-advantage", 1.0, 0.001, 100.0);
            double setbackVl = finiteConfig(
                    "movement.simulation.setback-violation-threshold", 1.0, 1.0, 1000.0);
            boolean setbackThresholdReached = offset >= immediateThreshold || advantage >= maxAdvantage;
            notifyStaff(player, data, String.format(java.util.Locale.ROOT,
                    "movement %s offset %.5f (advantage %.3f/%.3f, VL %d)",
                    verdict.check(), offset, advantage, maxCeiling, data.movementViolations()));

            if (setbackThresholdReached && data.movementViolations() >= setbackVl
                    && isSetbackEnforcementEnabled()) {
                setback(player, data);
                return;
            }

            // If the predictor found a compatible path but its residual exceeds Grim's
            // configured flag threshold, advance the accepted packet baseline to avoid drift.
            if (!verdict.suspicious()) {
                Location accepted = new Location(current.getWorld(), observation.x(), observation.y(),
                        observation.z(), observation.hasRotation() ? observation.yaw() : data.yaw(),
                        observation.hasRotation() ? observation.pitch() : data.pitch());
                data.accept(candidate, nowNanos, accepted);
            }
            return;
        }

        double decayMultiplier = finiteConfig(
                "movement.simulation.setback-decay-multiplier", 0.999, 0.0, 1.0);
        data.decaySimulationAdvantage(decayMultiplier);
        Location accepted = new Location(current.getWorld(), observation.x(), observation.y(), observation.z(),
                observation.hasRotation() ? observation.yaw() : data.yaw(),
                observation.hasRotation() ? observation.pitch() : data.pitch());
        data.accept(candidate, nowNanos, accepted);
        if (data.movementViolations() > 0
                && System.currentTimeMillis() - data.lastViolationMillis() > 1000L) {
            data.decayMovementViolations();
        }
    }

    private MovementEngine.Context movementContext(Player player, double yaw,
                                                   int speedAmplifier, int jumpAmplifier) {
        AttributeInstance movementAttribute = player.getAttribute(Attribute.MOVEMENT_SPEED);
        double movementSpeed = movementAttribute == null
                ? player.getWalkSpeed() / 2.0 : movementAttribute.getValue();
        double gravity = attributeValue(player, Attribute.GRAVITY, 0.08);
        double jumpStrength = attributeValue(player, Attribute.JUMP_STRENGTH, 0.42);
        return new MovementEngine.Context(false, movementSpeed, gravity, jumpStrength,
                groundFriction(player), 0.98, 0.3, blockSpeedFactor(player),
                speedAmplifier, jumpAmplifier, yaw, player.isSprinting(), player.isSneaking(),
                player.hasGravity());
    }

    private double attributeValue(Player player, Attribute attribute, double fallback) {
        AttributeInstance instance = player.getAttribute(attribute);
        if (instance == null || !Double.isFinite(instance.getValue())) {
            return fallback;
        }
        return instance.getValue();
    }

    private double groundFriction(Player player) {
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        return switch (below) {
            case ICE, PACKED_ICE -> 0.98;
            case BLUE_ICE -> 0.989;
            case SLIME_BLOCK -> 0.8;
            case HONEY_BLOCK -> 0.4;
            default -> 0.6;
        };
    }

    private double blockSpeedFactor(Player player) {
        Material inside = player.getLocation().getBlock().getType();
        return inside == Material.HONEY_BLOCK ? 0.4 : 1.0;
    }

    private MovementEngine.Settings movementSettings() {
        return new MovementEngine.Settings(
                finiteConfig("movement.prediction-tolerance", 0.10, 0.01, 0.5),
                finiteConfig("movement.max-packet-gap-seconds", 0.75, 0.05, 2.0),
                Math.max(1, Math.min(40, getConfig().getInt("movement.max-prediction-ticks", 15))),
                finiteConfig("movement.step-height", 0.6, 0.0, 1.5));
    }

    private MovementEngine.CollisionResolver collisionResolver(Player player, Location anchor) {
        BoundingBox referenceBox = player.getBoundingBox().clone();
        World world = anchor.getWorld();
        double anchorX = anchor.getX();
        double anchorY = anchor.getY();
        double anchorZ = anchor.getZ();
        return (position, desired, onGround, stepHeight) -> {
            BoundingBox startBox = referenceBox.clone().shift(
                    position.x() - anchorX, position.y() - anchorY, position.z() - anchorZ);
            MovementCollision direct = resolveAxes(world, startBox, desired);

            boolean canStep = stepHeight > 0.0 && (onGround
                    || direct.yCollided() && desired.y() < 0.0)
                    && (direct.xCollided() || direct.zCollided());
            if (!canStep) {
                return direct.toResult(desired, onGround);
            }

            BoundingBox stepBox = startBox.clone();
            AxisResolution up = clipAxis(world, stepBox, 1, stepHeight);
            if (up.distance() <= 1.0e-5) {
                return direct.toResult(desired, onGround);
            }
            AxisResolution stepX = clipAxis(world, stepBox, 0, desired.x());
            AxisResolution stepZ = clipAxis(world, stepBox, 2, desired.z());
            AxisResolution down = clipAxis(world, stepBox, 1, desired.y() - up.distance());
            double steppedHorizontal = stepX.distance() * stepX.distance()
                    + stepZ.distance() * stepZ.distance();
            double directHorizontal = direct.x().distance() * direct.x().distance()
                    + direct.z().distance() * direct.z().distance();
            if (steppedHorizontal <= directHorizontal + 1.0e-6) {
                return direct.toResult(desired, onGround);
            }

            double steppedY = up.distance() + down.distance();
            boolean steppedOnGround = down.collided() && desired.y() - up.distance() < 0.0;
            return new MovementEngine.CollisionResult(
                    new MovementEngine.Motion(stepX.distance(), steppedY, stepZ.distance()),
                    stepX.collided(), up.collided() || down.collided(), stepZ.collided(),
                    steppedOnGround);
        };
    }

    private MovementCollision resolveAxes(World world, BoundingBox startBox,
                                           MovementEngine.Motion desired) {
        BoundingBox box = startBox.clone();
        AxisResolution y = clipAxis(world, box, 1, desired.y());
        AxisResolution x = clipAxis(world, box, 0, desired.x());
        AxisResolution z = clipAxis(world, box, 2, desired.z());
        return new MovementCollision(x, y, z);
    }

    /**
     * Sweeps a player-sized box along one axis in short increments. On an unloaded chunk the
     * path is treated as unknown and is not clipped; validation never loads chunks.
     */
    private AxisResolution clipAxis(World world, BoundingBox box, int axis, double requested) {
        if (Math.abs(requested) < 1.0e-9) {
            return new AxisResolution(0.0, false);
        }
        int samples = Math.max(1, (int) Math.ceil(Math.abs(requested) / 0.1));
        double lastSafeFraction = 0.0;
        for (int i = 1; i <= samples; i++) {
            double fraction = i / (double) samples;
            BoundingBox candidate = box.clone().shift(axisX(axis, requested * fraction),
                    axisY(axis, requested * fraction), axisZ(axis, requested * fraction));
            if (!chunksLoaded(world, candidate)) {
                box.shift(axisX(axis, requested), axisY(axis, requested), axisZ(axis, requested));
                return new AxisResolution(requested, false);
            }
            if (!world.hasCollisionsIn(candidate)) {
                lastSafeFraction = fraction;
                continue;
            }

            double low = lastSafeFraction;
            double high = fraction;
            for (int iteration = 0; iteration < 10; iteration++) {
                double middle = (low + high) * 0.5;
                BoundingBox probe = box.clone().shift(axisX(axis, requested * middle),
                        axisY(axis, requested * middle), axisZ(axis, requested * middle));
                if (!chunksLoaded(world, probe) || world.hasCollisionsIn(probe)) {
                    high = middle;
                } else {
                    low = middle;
                }
            }
            double allowed = requested * low;
            box.shift(axisX(axis, allowed), axisY(axis, allowed), axisZ(axis, allowed));
            return new AxisResolution(allowed, true);
        }

        box.shift(axisX(axis, requested), axisY(axis, requested), axisZ(axis, requested));
        return new AxisResolution(requested, false);
    }

    private boolean chunksLoaded(World world, BoundingBox box) {
        int minChunkX = ((int) Math.floor(box.getMinX())) >> 4;
        int maxChunkX = ((int) Math.floor(box.getMaxX())) >> 4;
        int minChunkZ = ((int) Math.floor(box.getMinZ())) >> 4;
        int maxChunkZ = ((int) Math.floor(box.getMaxZ())) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    private double axisX(int axis, double value) {
        return axis == 0 ? value : 0.0;
    }

    private double axisY(int axis, double value) {
        return axis == 1 ? value : 0.0;
    }

    private double axisZ(int axis, double value) {
        return axis == 2 ? value : 0.0;
    }

    private boolean endsInsideCollision(Player player, MovementEngine.Position candidate) {
        Location actual = player.getLocation();
        if (actual.getWorld() == null) {
            return false;
        }
        BoundingBox box = player.getBoundingBox().clone()
                .shift(candidate.x() - actual.getX(), candidate.y() - actual.getY(),
                        candidate.z() - actual.getZ())
                .expand(-0.002);
        World world = actual.getWorld();
        if (!chunksLoaded(world, box)) {
            return false;
        }
        return world.hasCollisionsIn(box);
    }

    private double finiteConfig(String path, double fallback, double min, double max) {
        double value = getConfig().getDouble(path, fallback);
        if (!Double.isFinite(value)) {
            getLogger().warning("Invalid non-finite value for '" + path + "'; using " + fallback + ".");
            return fallback;
        }
        if (value < min || value > max) {
            double clamped = Math.max(min, Math.min(max, value));
            getLogger().warning("Value for '" + path + "' is out of range; clamped to " + clamped + ".");
            return clamped;
        }
        return value;
    }

    private boolean isExempt(Player player) {
        return MovementEnvironment.requiresDedicatedSimulation(MovementEnvironment.classify(player));
    }

    private void setback(Player player, PlayerData data) {
        Location safe = data.lastSafeLocation();
        if (safe == null || safe.getWorld() == null || !safe.getWorld().equals(player.getWorld())) {
            data.reset(player.getLocation(), 500);
            return;
        }
        boolean teleported = player.teleport(safe, PlayerTeleportEvent.TeleportCause.PLUGIN);
        if (teleported) {
            data.reset(safe, getConfig().getLong("movement.setback-grace-ms", 500));
            notifyStaff(player, data, "set back to last verified packet position", true);
        } else {
            data.reset(player.getLocation(), 500);
        }
    }

    private void report(Player player, PlayerData data, String check, String detail) {
        notifyStaff(player, data, check + ": " + detail);
    }

    private void notifyStaff(Player player, PlayerData data, String detail) {
        notifyStaff(player, data, detail, false);
    }

    private void notifyStaff(Player player, PlayerData data, String detail, boolean bypassCooldown) {
        if (!getConfig().getBoolean("notifications.enabled", true)) return;
        long now = System.currentTimeMillis();
        long cooldown = Math.max(0, getConfig().getLong("notifications.per-player-cooldown-ms", 1500));
        if (!bypassCooldown && now - data.lastNotificationMillis() < cooldown) return;
        data.markNotified(now);
        String message = "§8[§bLogicGuard§8] §7" + player.getName() + " §f" + detail;
        String permission = getConfig().getString("notifications.permission", "logicguard.notify");
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission(permission)) online.sendMessage(message);
        }
        getLogger().info(player.getName() + " " + detail);
    }

    private record AxisResolution(double distance, boolean collided) {
    }

    private record MovementCollision(AxisResolution x, AxisResolution y, AxisResolution z) {
        boolean xCollided() {
            return x.collided();
        }

        boolean yCollided() {
            return y.collided();
        }

        boolean zCollided() {
            return z.collided();
        }

        MovementEngine.CollisionResult toResult(MovementEngine.Motion desired, boolean previouslyOnGround) {
            boolean grounded = y.collided() && desired.y() < 0.0
                    || previouslyOnGround && desired.y() <= 0.0;
            return new MovementEngine.CollisionResult(
                    new MovementEngine.Motion(x.distance(), y.distance(), z.distance()),
                    x.collided(), y.collided(), z.collided(), grounded);
        }
    }
}
