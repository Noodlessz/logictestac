package dev.logicguard.data;

import dev.logicguard.movement.MovementEngine;
import org.bukkit.Location;
import org.bukkit.util.Vector;

public final class PlayerData {
    private Location lastSafeLocation;
    private MovementEngine.Position lastPacketPosition;
    private long lastPacketNanos;
    private long graceUntilNanos;
    private long lastViolationMillis;
    private long lastNotificationMillis;
    private int movementViolations;
    private double impulseX;
    private double impulseY;
    private double impulseZ;
    private long impulseNanos;

    public PlayerData(Location initial) {
        reset(initial, 750);
    }

    public void reset(Location location, long graceMillis) {
        this.lastSafeLocation = location.clone();
        this.lastPacketPosition = new MovementEngine.Position(location.getX(), location.getY(), location.getZ());
        this.lastPacketNanos = System.nanoTime();
        this.graceUntilNanos = this.lastPacketNanos + Math.max(0, graceMillis) * 1_000_000L;
        this.movementViolations = 0;
        this.lastViolationMillis = 0;
        this.impulseX = this.impulseY = this.impulseZ = 0.0;
        this.impulseNanos = 0L;
    }

    public boolean inGrace(long nowNanos) {
        return nowNanos < graceUntilNanos;
    }

    public Location lastSafeLocation() { return lastSafeLocation == null ? null : lastSafeLocation.clone(); }
    public MovementEngine.Position lastPacketPosition() { return lastPacketPosition; }
    public long lastPacketNanos() { return lastPacketNanos; }
    public int movementViolations() { return movementViolations; }
    public long lastViolationMillis() { return lastViolationMillis; }
    public long lastNotificationMillis() { return lastNotificationMillis; }

    /** Store only server-applied impulses (PlayerVelocityEvent), not ordinary running velocity. */
    public void recordVelocityImpulse(Vector velocity) {
        this.impulseX = velocity.getX();
        this.impulseY = velocity.getY();
        this.impulseZ = velocity.getZ();
        this.impulseNanos = System.nanoTime();
    }

    public double impulseX(long nowNanos) { return decayedImpulse(impulseX, nowNanos); }
    public double impulseY(long nowNanos) { return decayedImpulse(impulseY, nowNanos); }
    public double impulseZ(long nowNanos) { return decayedImpulse(impulseZ, nowNanos); }

    private double decayedImpulse(double value, long nowNanos) {
        if (impulseNanos == 0L || nowNanos <= impulseNanos) return 0.0;
        long age = nowNanos - impulseNanos;
        if (age >= 1_000_000_000L) return 0.0;
        // Knockback is strongest immediately and should not grant a permanent speed allowance.
        return value * Math.exp(-age / 300_000_000.0);
    }

    /** Advance only the packet baseline during teleport/join grace; do not promote it to a safe setback. */
    public void observeDuringGrace(MovementEngine.Position position, long packetNanos) {
        if (position == null || !position.isFinite() || packetNanos <= lastPacketNanos) return;
        this.lastPacketPosition = position;
        this.lastPacketNanos = packetNanos;
    }

    public void accept(MovementEngine.Position position, long packetNanos, Location location) {
        if (position == null || !position.isFinite() || location == null) return;
        if (packetNanos <= lastPacketNanos) return;
        this.lastPacketPosition = position;
        this.lastPacketNanos = packetNanos;
        this.lastSafeLocation = location.clone();
    }

    public void addMovementViolation(long nowMillis) {
        this.movementViolations++;
        this.lastViolationMillis = nowMillis;
    }

    public void decayMovementViolations() {
        if (movementViolations > 0) movementViolations--;
    }

    public void clearMovementViolations() { movementViolations = 0; }
    public void markNotified(long nowMillis) { lastNotificationMillis = nowMillis; }
}
