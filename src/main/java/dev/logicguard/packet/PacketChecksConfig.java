package dev.logicguard.packet;

/** Immutable thread-safe snapshot read by PacketEvents callbacks. */
public record PacketChecksConfig(boolean logicEnabled, boolean heldSlotEnabled, boolean cancelHeldSlot,
                                 boolean entityActionEnabled, boolean cancelEntityAction,
                                 boolean teleportAckEnabled, boolean cancelUnexpectedTeleportConfirmations,
                                 boolean movementPacketEnabled, boolean cancelInvalidMovement,
                                 double maxAbsoluteCoordinate, double maxAbsolutePitch) {
    public PacketChecksConfig {
        if (!Double.isFinite(maxAbsoluteCoordinate) || maxAbsoluteCoordinate < 1.0
                || maxAbsoluteCoordinate > 30_000_000.0) {
            maxAbsoluteCoordinate = 30_000_000.0;
        }
        if (!Double.isFinite(maxAbsolutePitch) || maxAbsolutePitch < 1.0
                || maxAbsolutePitch > 90.001) {
            maxAbsolutePitch = 90.001;
        }
    }
}
