package dev.logicguard.packet;

import dev.logicguard.movement.MovementEngine;

import java.util.UUID;

public record PacketObservation(UUID playerId, Type type, long timestampNanos,
                                double x, double y, double z, float yaw, float pitch, boolean hasRotation,
                                MovementEngine.Input input, String check, String detail) {
    public enum Type { MOVEMENT, INPUT, ROTATION, LOGIC_VIOLATION }

    public static PacketObservation movement(UUID id, long timestamp, double x, double y, double z,
                                              float yaw, float pitch, boolean hasRotation) {
        return new PacketObservation(id, Type.MOVEMENT, timestamp, x, y, z, yaw, pitch,
                hasRotation, null, "", "");
    }

    public static PacketObservation input(UUID id, long timestamp, MovementEngine.Input input) {
        return new PacketObservation(id, Type.INPUT, timestamp, 0, 0, 0, 0, 0,
                false, input, "", "");
    }

    public static PacketObservation rotation(UUID id, long timestamp, float yaw, float pitch) {
        return new PacketObservation(id, Type.ROTATION, timestamp, 0, 0, 0, yaw, pitch,
                true, null, "", "");
    }

    public static PacketObservation violation(UUID id, String check, String detail) {
        return new PacketObservation(id, Type.LOGIC_VIOLATION, System.nanoTime(),
                0, 0, 0, 0, 0, false, null, check, detail);
    }
}
