package dev.logicguard.packet;

import java.util.UUID;

public record PacketObservation(UUID playerId, Type type, long timestampNanos,
                                double x, double y, double z, float yaw, float pitch, boolean hasRotation,
                                String check, String detail) {
    public enum Type { MOVEMENT, LOGIC_VIOLATION }

    public static PacketObservation movement(UUID id, long timestamp, double x, double y, double z,
                                              float yaw, float pitch, boolean hasRotation) {
        return new PacketObservation(id, Type.MOVEMENT, timestamp, x, y, z, yaw, pitch, hasRotation, "", "");
    }

    public static PacketObservation violation(UUID id, String check, String detail) {
        return new PacketObservation(id, Type.LOGIC_VIOLATION, System.nanoTime(),
                0, 0, 0, 0, 0, false, check, detail);
    }
}
