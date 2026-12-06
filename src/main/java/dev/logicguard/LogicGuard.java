package dev.logicguard;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import dev.logicguard.command.LogicGuardCommand;
import dev.logicguard.data.PlayerData;
import dev.logicguard.data.PlayerDataManager;
import dev.logicguard.listener.PlayerLifecycleListener;
import dev.logicguard.movement.MovementEngine;
import dev.logicguard.packet.LogicPacketListener;
import dev.logicguard.packet.PacketChecksConfig;
import dev.logicguard.packet.PacketInvariantState;
import dev.logicguard.packet.PacketObservation;
import dev.logicguard.packet.TeleportAckTracker;
import dev.logicguard.packet.TeleportPacketSendListener;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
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

    public PacketChecksConfig packetChecksConfig() { return packetChecksConfig; }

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
        if (!observations.offer(observation)) droppedObservations.incrementAndGet();
    }

    public int dataSize() { return dataManager.size(); }
    public int packetQueueSize() { return observations.size(); }
    public long droppedObservations() { return droppedObservations.get(); }

    private void processObservations() {
        int limit = Math.max(32, Math.min(8192,
                getConfig().getInt("movement.max-packets-processed-per-tick", 1024)));
        for (int i = 0; i < limit; i++) {
            PacketObservation observation = observations.poll();
            if (observation == null) return;
            Player player = Bukkit.getPlayer(observation.playerId());
            if (player == null || !player.isOnline()) continue;
            PlayerData data = dataManager.get(player);

            if (observation.type() == PacketObservation.Type.LOGIC_VIOLATION) {
                report(player, data, observation.check(), observation.detail());
            } else {
                processMovement(player, data, observation);
            }
        }
    }

    private void processMovement(Player player, PlayerData data, PacketObservation observation) {
        if (!getConfig().getBoolean("movement.enabled", true)) return;
        long nowNanos = observation.timestampNanos();
        MovementEngine.Position candidate = new MovementEngine.Position(
                observation.x(), observation.y(), observation.z());
        // Ignore queued packets that predate a teleport/respawn reset.
        if (nowNanos <= data.lastPacketNanos()) return;
        if (data.inGrace(nowNanos)) {
            data.observeDuringGrace(candidate, nowNanos);
            return;
        }

        Location current = player.getLocation();
        if (current.getWorld() == null) return;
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
            data.clearMovementViolations();
            return;
        }

        PotionEffect speed = player.getPotionEffect(PotionEffectType.SPEED);
        PotionEffect jump = player.getPotionEffect(PotionEffectType.JUMP_BOOST);
        int speedAmp = speed == null ? -1 : speed.getAmplifier();
        int jumpAmp = jump == null ? -1 : jump.getAmplifier();
        MovementEngine.Settings settings = movementSettings();
        MovementEngine.Context impulseContext = new MovementEngine.Context(false, speedAmp, jumpAmp,
                data.impulseX(nowNanos), data.impulseY(nowNanos), data.impulseZ(nowNanos));
        MovementEngine.Verdict verdict = MovementEngine.evaluate(previous, candidate,
                Math.max(0, nowNanos - data.lastPacketNanos()), impulseContext, settings);

        if (!verdict.suspicious() && getConfig().getBoolean("collision.endpoint-check-enabled", true)
                && endsInsideCollision(player, candidate)) {
            verdict = new MovementEngine.Verdict(true, "collision-endpoint", 1.0, 0.0,
                    verdict.elapsedSeconds());
        }

        if (verdict.suspicious()) {
            long nowMillis = System.currentTimeMillis();
            long decayMillis = getConfig().getLong("movement.violation-decay-seconds", 4) * 1000L;
            if (nowMillis - data.lastViolationMillis() > decayMillis) data.clearMovementViolations();
            data.addMovementViolation(nowMillis);
            notifyStaff(player, data, String.format(java.util.Locale.ROOT,
                    "movement %s %.3f > %.3f (VL %d)", verdict.check(), verdict.observed(),
                    verdict.allowed(), data.movementViolations()));

            int threshold = Math.max(1, getConfig().getInt("movement.violations-before-setback", 3));
            if (data.movementViolations() >= threshold && getConfig().getBoolean("setback.enabled", true)) {
                setback(player, data);
            }
            return;
        }

        Location accepted = new Location(current.getWorld(), observation.x(), observation.y(), observation.z(),
                observation.hasRotation() ? observation.yaw() : current.getYaw(),
                observation.hasRotation() ? observation.pitch() : current.getPitch());
        data.accept(candidate, nowNanos, accepted);
        if (data.movementViolations() > 0 &&
                System.currentTimeMillis() - data.lastViolationMillis() > 1000L) {
            data.decayMovementViolations();
        }
    }

    /**
     * Rejects a candidate whose player-sized bounding box ends inside a solid collision shape.
     * This deliberately checks only the endpoint: a straight-line sweep creates false positives
     * for legitimate step-up and axis-resolved movement. Full path collision belongs in the
     * version-pinned movement simulator, not this conservative endpoint guard.
     */
    private boolean endsInsideCollision(Player player, MovementEngine.Position candidate) {
        Location actual = player.getLocation();
        if (actual.getWorld() == null) return false;
        BoundingBox box = player.getBoundingBox().clone()
                .shift(candidate.x() - actual.getX(), candidate.y() - actual.getY(),
                        candidate.z() - actual.getZ())
                .expand(-0.002);
        var world = actual.getWorld();
        int minChunkX = ((int) Math.floor(box.getMinX())) >> 4;
        int maxChunkX = ((int) Math.floor(box.getMaxX())) >> 4;
        int minChunkZ = ((int) Math.floor(box.getMinZ())) >> 4;
        int maxChunkZ = ((int) Math.floor(box.getMaxZ())) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                // Never load chunks as a side effect of anti-cheat validation.
                if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
            }
        }
        return world.hasCollisionsIn(box);
    }

    private MovementEngine.Settings movementSettings() {
        return new MovementEngine.Settings(
                finiteConfig("movement.max-horizontal-speed", 8.5, 1.0, 50.0),
                finiteConfig("movement.max-upward-speed", 9.5, 1.0, 50.0),
                finiteConfig("movement.horizontal-buffer", 0.08, 0.0, 5.0),
                finiteConfig("movement.vertical-buffer", 0.10, 0.0, 5.0),
                finiteConfig("movement.velocity-multiplier", 1.25, 0.0, 10.0),
                finiteConfig("movement.max-packet-gap-seconds", 0.75, 0.05, 2.0));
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
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) return true;
        if (player.isDead() || player.isSleeping()) return true;
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle()
                || player.isSwimming() || player.isClimbing() || player.isInBubbleColumn()) return true;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return true;
        // Fluids and riptide have movement rules that differ from ordinary walking physics.
        if (player.isInWater() || player.isInLava() || player.isRiptiding()) return true;
        // Bounce blocks can add large server-authoritative vertical impulses.
        var feetBlock = player.getLocation().getBlock();
        if (feetBlock.getType() == org.bukkit.Material.SLIME_BLOCK) return true;
        return feetBlock.getY() > player.getWorld().getMinHeight()
                && feetBlock.getRelative(org.bukkit.block.BlockFace.DOWN).getType() == org.bukkit.Material.SLIME_BLOCK;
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
}
