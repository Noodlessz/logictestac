package dev.logicguard.movement;

import dev.logicguard.packet.PacketChecksConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PacketChecksConfigTest {
    @Test
    void nonFiniteCoordinateLimitFallsBackToProtocolMaximum() {
        PacketChecksConfig config = new PacketChecksConfig(true, true, true, true, true,
                true, true, true, true, Double.NaN, 90.0);
        assertEquals(30_000_000.0, config.maxAbsoluteCoordinate(), 0.0);
    }

    @Test
    void coordinateLimitCannotExceedProtocolMaximum() {
        PacketChecksConfig config = new PacketChecksConfig(true, true, true, true, true,
                true, true, true, true, 99_000_000.0, 90.0);
        assertEquals(30_000_000.0, config.maxAbsoluteCoordinate(), 0.0);
    }

    @Test
    void pitchLimitCannotExceedVerticalProtocolRange() {
        PacketChecksConfig config = new PacketChecksConfig(true, true, true, true, true,
                true, true, true, true, 30_000_000.0, 180.0);
        assertEquals(90.001, config.maxAbsolutePitch(), 0.0);
    }

    @Test
    void validConfigurationIsPreserved() {
        PacketChecksConfig config = new PacketChecksConfig(true, false, false, true, true,
                true, true, true, false, 1_000_000.0, 89.0);
        assertEquals(1_000_000.0, config.maxAbsoluteCoordinate(), 0.0);
        assertEquals(89.0, config.maxAbsolutePitch(), 0.0);
        assertFalse(config.heldSlotEnabled());
        assertFalse(config.cancelInvalidMovement());
    }
}
