package dev.logicguard.data;

import dev.logicguard.movement.MovementEngine;
import dev.logicguard.movement.PredictionReconciler;
import org.bukkit.Location;
import org.bukkit.util.Vector;

public final class PlayerData {
    private Location lastSafeLocation;
    private MovementEngine.Position lastPacketPosition;
    private long lastPacketNanos;
    private long graceUntilNanos;
    private long lastInputNanos;
    private long lastRotationNanos;
    private long lastViolationMillis;
    private long lastNotificationMillis;
    private int movementViolations;
    private double simulationAdvantage;
    private float yaw;
    private float pitch;
    private final PredictionReconciler predictionReconciler = new PredictionReconciler();
    private MovementEngine.Input movementInput = MovementEngine.Input.unknown();

    public PlayerData(Location initial) {
        reset(initial, 750);
    }

    public void reset(Location location, long graceMillis) {
        this.lastSafeLocation = location.clone();
        this.lastPacketPosition = new MovementEngine.Position(location.getX(), location.getY(), location.getZ());
        this.lastPacketNanos = System.nanoTime();
        this.graceUntilNanos = this.lastPacketNanos + Math.max(0, graceMillis) * 1_000_000L;
        this.lastInputNanos = 0L;
        this.lastRotationNanos = this.lastPacketNanos;
        this.yaw = location.getYaw();
        this.pitch = location.getPitch();
        this.movementInput = MovementEngine.Input.unknown();
        this.predictionReconciler.reset(MovementEngine.MotionState.initial());
        this.movementViolations = 0;
        this.simulationAdvantage = 0.0;
        this.lastViolationMillis = 0;
    }

    public boolean inGrace(long nowNanos) { return nowNanos < graceUntilNanos; }
    public Location lastSafeLocation() { return lastSafeLocation == null ? null : lastSafeLocation.clone(); }
    public MovementEngine.Position lastPacketPosition() { return lastPacketPosition; }
    public long lastPacketNanos() { return lastPacketNanos; }
    public MovementEngine.MotionState motionState() {
        return predictionReconciler.hypotheses().getFirst();
    }
    public PredictionReconciler predictionReconciler() { return predictionReconciler; }
    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
    public int movementViolations() { return movementViolations; }
    public double simulationAdvantage() { return simulationAdvantage; }
    public long lastViolationMillis() { return lastViolationMillis; }
    public long lastNotificationMillis() { return lastNotificationMillis; }

    public MovementEngine.Input movementInput(long nowNanos) {
        return lastInputNanos != 0L && nowNanos - lastInputNanos <= 250_000_000L
                ? movementInput : MovementEngine.Input.unknown();
    }

    /** Server velocity replaces the prior client velocity, rather than adding a distance allowance. */
    public void recordVelocityImpulse(Vector velocity, boolean onGround) {
        if (velocity == null || !Double.isFinite(velocity.getX()) || !Double.isFinite(velocity.getY())
                || !Double.isFinite(velocity.getZ())) return;
        predictionReconciler.reset(new MovementEngine.MotionState(
                velocity.getX(), velocity.getY(), velocity.getZ(), onGround));
    }

    public void recordMovementInput(MovementEngine.Input input, long packetNanos) {
        if (input == null || packetNanos <= lastInputNanos) return;
        movementInput = input;
        lastInputNanos = packetNanos;
    }

    public void recordRotation(float yaw, float pitch, long packetNanos) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || packetNanos <= lastRotationNanos) return;
        this.yaw = yaw;
        this.pitch = pitch;
        lastRotationNanos = packetNanos;
    }

    public void setMotionState(MovementEngine.MotionState state) {
        if (state != null && state.isFinite()) predictionReconciler.reset(state);
    }

    public void observeDuringGrace(MovementEngine.Position position, long packetNanos) {
        if (position == null || !position.isFinite() || packetNanos <= lastPacketNanos) return;
        lastPacketPosition = position;
        lastPacketNanos = packetNanos;
    }

    public void accept(MovementEngine.Position position, long packetNanos, Location location) {
        if (position == null || !position.isFinite() || location == null || packetNanos <= lastPacketNanos) return;
        lastPacketPosition = position;
        lastPacketNanos = packetNanos;
        lastSafeLocation = location.clone();
        recordRotation(location.getYaw(), location.getPitch(), packetNanos);
    }

    /** Adds a prediction offset to the bounded Grim-style cumulative advantage. */
    public double addSimulationAdvantage(double offset, double ceiling) {
        if (Double.isFinite(offset) && offset > 0.0) {
            simulationAdvantage = Math.min(Math.max(0.0, ceiling), simulationAdvantage + offset);
        }
        return simulationAdvantage;
    }

    /** Decays cumulative advantage on a packet below the configured simulation threshold. */
    public double decaySimulationAdvantage(double multiplier) {
        if (Double.isFinite(multiplier) && multiplier >= 0.0 && multiplier <= 1.0) {
            simulationAdvantage *= multiplier;
        }
        return simulationAdvantage;
    }

    public void addMovementViolation(long nowMillis) {
        movementViolations++;
        lastViolationMillis = nowMillis;
    }

    public void decayMovementViolations() {
        if (movementViolations > 0) movementViolations--;
    }

    public void clearMovementViolations() { movementViolations = 0; }
    public void markNotified(long nowMillis) { lastNotificationMillis = nowMillis; }
}
